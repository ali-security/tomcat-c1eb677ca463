/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.apache.tomcat.websocket;

import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.CloseReason;
import jakarta.websocket.CloseReason.CloseCodes;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Encoder;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.SendHandler;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerEndpointConfig;

import org.junit.Assert;
import org.junit.Test;

import org.apache.tomcat.InstanceManager;

public class TestWsSession {

    /*
     * The encoders created before an encoder fails to initialise must be released (including via the instance manager)
     * since the session is never created and nothing else will release them.
     */
    @Test
    public void testServerSessionEncoderInitFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterServerEndpoint.class, "/")
                .encoders(List.of(TesterEncoder.class, TesterEncoderInitFailure.class)).build();

        try {
            createServerSession(instanceManager, new TesterRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(2, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
        for (Object encoder : instanceManager.getCreated(TesterEncoder.class)) {
            Assert.assertTrue(((TesterEncoder) encoder).isDestroyed());
        }
        Assert.assertEquals(0, instanceManager.getCreated(Endpoint.class).size());
    }


    /*
     * The encoders created before an encoder can not be created must be released.
     */
    @Test
    public void testServerSessionEncoderCreateFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterServerEndpoint.class, "/")
                .encoders(List.of(TesterEncoder.class, TesterEncoderNoDefaultConstructor.class)).build();

        try {
            createServerSession(instanceManager, new TesterRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getCreated(Endpoint.class).size());
    }


    /*
     * The encoders must be released if the server endpoint instance can not be created.
     */
    @Test
    public void testServerSessionEndpointCreateFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterEndpointConstructorFailure.class, "/")
                .encoders(List.of(TesterEncoder.class)).build();

        try {
            createServerSession(instanceManager, new TesterRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
    }


    /*
     * The encoders must be released if the configurator fails to provide the server endpoint instance.
     */
    @Test
    public void testServerSessionConfiguratorFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterServerEndpoint.class, "/")
                .encoders(List.of(TesterEncoder.class)).configurator(new TesterConfiguratorFailure()).build();

        try {
            createServerSession(instanceManager, new TesterRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getCreated(Endpoint.class).size());
    }


    /*
     * The encoders must be released if the server endpoint instance provided by the configurator can not be
     * registered with the instance manager.
     */
    @Test
    public void testServerSessionEndpointRegistrationFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterServerEndpoint.class, "/")
                .encoders(List.of(TesterEncoder.class)).configurator(new TesterConfigurator()).build();
        instanceManager.setFailRegistration(true);

        try {
            createServerSession(instanceManager, new TesterRemoteEndpoint(), sec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
    }


    /*
     * The encoders must be released if the client endpoint instance can not be obtained.
     */
    @Test
    public void testClientSessionEndpointFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ClientEndpointConfig cec = ClientEndpointConfig.Builder.create().encoders(List.of(TesterEncoder.class)).build();

        ClientEndpointHolder holder = new ClientEndpointHolder() {

            @Override
            public String getClassName() {
                return TesterServerEndpoint.class.getName();
            }

            @Override
            public Endpoint getInstance(InstanceManager im) throws DeploymentException {
                throw new IllegalStateException("Endpoint failure triggered by test");
            }
        };

        try {
            createClientSession(instanceManager, holder, new TesterRemoteEndpoint(), cec);
            Assert.fail("Session creation should have failed");
        } catch (IllegalStateException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
    }


    /*
     * The encoders must be released if the client endpoint instance can not be created.
     */
    @Test
    public void testClientSessionEndpointCreateFailureReleasesEncoders() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ClientEndpointConfig cec = ClientEndpointConfig.Builder.create().encoders(List.of(TesterEncoder.class)).build();

        try {
            createClientSession(instanceManager, new EndpointClassHolder(TesterEndpointConstructorFailure.class),
                    new TesterRemoteEndpoint(), cec);
            Assert.fail("Session creation should have failed");
        } catch (DeploymentException expected) {
            // Expected
        }

        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
    }


    /*
     * A session for a connection that could not be fully established (the transformation is never set on the remote
     * endpoint) must be closed - releasing the endpoint instance, the encoders and the connection - without waiting
     * for a closing handshake that will never happen.
     */
    @Test
    public void testCloseImmediatelyReleasesResources() throws Exception {
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        TesterRemoteEndpoint remoteEndpoint = new TesterRemoteEndpoint();
        ServerEndpointConfig sec = ServerEndpointConfig.Builder.create(TesterServerEndpoint.class, "/")
                .encoders(List.of(TesterEncoder.class)).build();

        WsSession wsSession = createServerSession(instanceManager, remoteEndpoint, sec);
        Assert.assertEquals(1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(1, instanceManager.getCreated(TesterServerEndpoint.class).size());

        wsSession.closeImmediately(new CloseReason(CloseCodes.CLOSED_ABNORMALLY, "Test"));

        Assert.assertTrue(wsSession.isClosed());
        Assert.assertTrue(remoteEndpoint.isClosed());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(TesterServerEndpoint.class).size());
        TesterServerEndpoint endpoint =
                (TesterServerEndpoint) instanceManager.getCreated(TesterServerEndpoint.class).get(0);
        Assert.assertEquals(1, endpoint.getOnCloseCount());

        // A repeated call must be a NO-OP
        wsSession.closeImmediately(new CloseReason(CloseCodes.CLOSED_ABNORMALLY, "Test"));
        Assert.assertEquals(1, endpoint.getOnCloseCount());
        Assert.assertEquals(1, instanceManager.getDestroyed(Encoder.class).size());
        Assert.assertEquals(1, instanceManager.getDestroyed(TesterServerEndpoint.class).size());
    }


    private static WsSession createServerSession(InstanceManager instanceManager,
            WsRemoteEndpointImplBase remoteEndpoint, ServerEndpointConfig sec) throws DeploymentException {
        WsWebSocketContainer container = new WsWebSocketContainer();
        container.setInstanceManager(instanceManager);
        return new WsSession(remoteEndpoint, container, null, null, null, null, null, Collections.emptyList(), null,
                Collections.emptyMap(), false, sec);
    }


    private static WsSession createClientSession(InstanceManager instanceManager, ClientEndpointHolder holder,
            WsRemoteEndpointImplBase remoteEndpoint, ClientEndpointConfig cec) throws DeploymentException {
        WsWebSocketContainer container = new WsWebSocketContainer();
        container.setInstanceManager(instanceManager);
        return new WsSession(holder, remoteEndpoint, container, Collections.emptyList(), null, Collections.emptyMap(),
                false, cec);
    }


    @Test
    public void testAppendCloseReasonWithTruncation01() {
        doTestAppendCloseReasonWithTruncation(100);
    }


    @Test
    public void testAppendCloseReasonWithTruncation02() {
        doTestAppendCloseReasonWithTruncation(119);
    }


    @Test
    public void testAppendCloseReasonWithTruncation03() {
        doTestAppendCloseReasonWithTruncation(120);
    }


    @Test
    public void testAppendCloseReasonWithTruncation04() {
        doTestAppendCloseReasonWithTruncation(121);
    }


    @Test
    public void testAppendCloseReasonWithTruncation05() {
        doTestAppendCloseReasonWithTruncation(122);
    }


    @Test
    public void testAppendCloseReasonWithTruncation06() {
        doTestAppendCloseReasonWithTruncation(123);
    }


    @Test
    public void testAppendCloseReasonWithTruncation07() {
        doTestAppendCloseReasonWithTruncation(124);
    }


    @Test
    public void testAppendCloseReasonWithTruncation08() {
        doTestAppendCloseReasonWithTruncation(125);
    }


    @Test
    public void testAppendCloseReasonWithTruncation09() {
        doTestAppendCloseReasonWithTruncation(150);
    }


    private void doTestAppendCloseReasonWithTruncation(int reasonLength) {
        StringBuilder reason = new StringBuilder(reasonLength);
        for (int i = 0; i < reasonLength; i++) {
            reason.append('a');
        }

        ByteBuffer buf = ByteBuffer.allocate(256);

        WsSession.appendCloseReasonWithTruncation(buf, reason.toString());

        // Check the position and contents
        if (reasonLength <= 123) {
            Assert.assertEquals(reasonLength, buf.position());
            for (int i = 0; i < reasonLength; i++) {
                Assert.assertEquals('a', buf.get(i));
            }
        } else {
            // Must have been truncated
            Assert.assertEquals(123, buf.position());
            for (int i = 0; i < 120; i++) {
                Assert.assertEquals('a', buf.get(i));
            }
            Assert.assertEquals(0xE2, buf.get(120) & 0xFF);
            Assert.assertEquals(0x80, buf.get(121) & 0xFF);
            Assert.assertEquals(0xA6, buf.get(122) & 0xFF);
        }
    }


    /*
     * A remote endpoint that is not connected to anything. Nothing is written to it in these tests.
     */
    private static class TesterRemoteEndpoint extends WsRemoteEndpointImplBase {

        private final ReentrantLock lock = new ReentrantLock();
        private volatile boolean doCloseCalled = false;

        @Override
        protected void doWrite(SendHandler handler, long blockingWriteTimeoutExpiry, ByteBuffer... data) {
            throw new UnsupportedOperationException();
        }

        @Override
        protected boolean isMasked() {
            return false;
        }

        @Override
        protected void doClose() {
            doCloseCalled = true;
        }

        @Override
        protected ReentrantLock getLock() {
            return lock;
        }

        boolean isClosed() {
            return doCloseCalled;
        }
    }


    public static class TesterServerEndpoint extends Endpoint {

        private final AtomicInteger onCloseCount = new AtomicInteger();

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }

        @Override
        public void onClose(Session session, CloseReason closeReason) {
            onCloseCount.incrementAndGet();
        }

        public int getOnCloseCount() {
            return onCloseCount.get();
        }
    }


    public static class TesterEndpointConstructorFailure extends Endpoint {

        public TesterEndpointConstructorFailure() {
            throw new IllegalStateException("Endpoint constructor failure triggered by test");
        }

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    public static class TesterEncoder implements Encoder.Text<String> {

        private volatile boolean destroyed = false;

        @Override
        public String encode(String object) {
            return object;
        }

        @Override
        public void destroy() {
            destroyed = true;
        }

        public boolean isDestroyed() {
            return destroyed;
        }
    }


    public static class TesterEncoderInitFailure implements Encoder.Text<Integer> {

        @Override
        public void init(EndpointConfig endpointConfig) {
            throw new IllegalStateException("Encoder initialisation failure triggered by test");
        }

        @Override
        public String encode(Integer object) {
            return object.toString();
        }
    }


    public static class TesterEncoderNoDefaultConstructor implements Encoder.Text<Long> {

        public TesterEncoderNoDefaultConstructor(@SuppressWarnings("unused") String unused) {
            // NO-OP
        }

        @Override
        public String encode(Long object) {
            return object.toString();
        }
    }


    public static class TesterConfigurator extends ServerEndpointConfig.Configurator {

        @Override
        public <T> T getEndpointInstance(Class<T> clazz) throws InstantiationException {
            try {
                return clazz.getConstructor().newInstance();
            } catch (ReflectiveOperationException e) {
                InstantiationException ie = new InstantiationException();
                ie.initCause(e);
                throw ie;
            }
        }
    }


    public static class TesterConfiguratorFailure extends ServerEndpointConfig.Configurator {

        @Override
        public <T> T getEndpointInstance(Class<T> clazz) throws InstantiationException {
            throw new IllegalStateException("Configurator failure triggered by test");
        }
    }
}
