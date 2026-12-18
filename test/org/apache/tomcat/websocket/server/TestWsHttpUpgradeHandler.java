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
package org.apache.tomcat.websocket.server;

import java.io.IOException;
import java.net.URI;
import java.util.List;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.Encoder;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.OnMessage;
import jakarta.websocket.Session;
import jakarta.websocket.WebSocketContainer;
import jakarta.websocket.server.ServerEndpoint;
import jakarta.websocket.server.ServerEndpointConfig;

import org.junit.Assert;
import org.junit.Test;

import org.apache.catalina.Context;
import org.apache.catalina.servlets.DefaultServlet;
import org.apache.catalina.startup.Tomcat;
import org.apache.tomcat.websocket.TestWsSession.TesterEncoder;
import org.apache.tomcat.websocket.TesterInstanceManager;
import org.apache.tomcat.websocket.TesterMessageCountClient.TesterProgrammaticEndpoint;
import org.apache.tomcat.websocket.WebSocketBaseTest;
import org.apache.tomcat.websocket.WsWebSocketContainer;
import org.apache.tomcat.websocket.pojo.PojoEndpointBase;

/*
 * Tests that the resources associated with a WebSocket session - notably the end point instance and the encoders
 * obtained from the instance manager - are released when the connection can not be established.
 */
public class TestWsHttpUpgradeHandler extends WebSocketBaseTest {

    // 10s should be plenty here
    private static final int WAIT_COUNT = 100;
    private static final int WAIT_INTERVAL_MS = 100;


    @Test
    public void testOnOpenFailureReleasesResources() throws Exception {
        doTestOnOpenFailure(OnOpenFailureConfig.class, OnOpenFailureConfig.PATH, OnOpenFailureEndpoint.class);
    }


    @Test
    public void testOnOpenAndOnErrorFailureReleasesResources() throws Exception {
        doTestOnOpenFailure(OnOpenAndOnErrorFailureConfig.class, OnOpenAndOnErrorFailureConfig.PATH,
                OnOpenAndOnErrorFailureEndpoint.class);
    }


    @Test
    public void testOnOpenCloseThenFailureReleasesResources() throws Exception {
        doTestOnOpenFailure(OnOpenCloseThenFailureConfig.class, OnOpenCloseThenFailureConfig.PATH,
                OnOpenCloseThenFailureEndpoint.class);
    }


    @Test
    public void testPojoEndpointInstanceDestroyed() throws Exception {
        TesterInstanceManager instanceManager = startServerWithInstanceManager(PojoConfig.class);

        WebSocketContainer wsContainer = ContainerProvider.getWebSocketContainer();
        Session clientSession = wsContainer.connectToServer(TesterProgrammaticEndpoint.class,
                ClientEndpointConfig.Builder.create().build(),
                new URI("ws://localhost:" + getPort() + PojoConfig.PATH));
        clientSession.close();

        int count = 0;
        while (count < WAIT_COUNT && instanceManager.getDestroyed(PojoEndpoint.class).isEmpty()) {
            Thread.sleep(WAIT_INTERVAL_MS);
            count++;
        }

        // The POJO the instance manager created must be destroyed rather than the wrapper the WebSocket
        // implementation uses internally
        Assert.assertEquals(1, instanceManager.getCreated(PojoEndpoint.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(PojoEndpoint.class).size());
        Assert.assertEquals(0, instanceManager.getDestroyed(PojoEndpointBase.class).size());

        ((WsWebSocketContainer) wsContainer).destroy();
    }


    private void doTestOnOpenFailure(Class<? extends WsContextListener> configClass, String path,
            Class<? extends Endpoint> endpointClass) throws Exception {
        TesterInstanceManager instanceManager = startServerWithInstanceManager(configClass);

        // Deployment may create (and destroy) encoder instances to validate them
        int encodersBefore = instanceManager.getCreated(Encoder.class).size();

        WebSocketContainer wsContainer = ContainerProvider.getWebSocketContainer();
        wsContainer.connectToServer(TesterProgrammaticEndpoint.class, ClientEndpointConfig.Builder.create().build(),
                new URI("ws://localhost:" + getPort() + path));

        /*
         * Wait for the server to release the resources. The client session is deliberately not closed here, since the
         * server would then process the client's close message which hides any failure of the server to release the
         * resources when the connection could not be established.
         */
        int count = 0;
        while (count < WAIT_COUNT && !isReleased(instanceManager, endpointClass, encodersBefore)) {
            Thread.sleep(WAIT_INTERVAL_MS);
            count++;
        }

        Assert.assertEquals(1, instanceManager.getCreated(endpointClass).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(endpointClass).size());
        Assert.assertEquals(encodersBefore + 1, instanceManager.getCreated(Encoder.class).size());
        Assert.assertEquals(0, instanceManager.getNotDestroyed(Encoder.class).size());
        for (Object encoder : instanceManager.getCreated(TesterEncoder.class)) {
            Assert.assertTrue(((TesterEncoder) encoder).isDestroyed());
        }

        ((WsWebSocketContainer) wsContainer).destroy();
    }


    private static boolean isReleased(TesterInstanceManager instanceManager, Class<?> endpointClass,
            int encodersBefore) {
        return instanceManager.getCreated(endpointClass).size() > 0 &&
                instanceManager.getNotDestroyed(endpointClass).isEmpty() &&
                instanceManager.getCreated(Encoder.class).size() > encodersBefore &&
                instanceManager.getNotDestroyed(Encoder.class).isEmpty();
    }


    private TesterInstanceManager startServerWithInstanceManager(Class<? extends WsContextListener> configClass)
            throws Exception {
        Tomcat tomcat = getTomcatInstance();
        // No file system docBase required
        Context ctx = getProgrammaticRootContext();
        TesterInstanceManager instanceManager = new TesterInstanceManager();
        ctx.setInstanceManager(instanceManager);
        ctx.addApplicationListener(configClass.getName());
        Tomcat.addServlet(ctx, "default", new DefaultServlet());
        ctx.addServletMapping("/", "default");

        tomcat.start();

        return instanceManager;
    }


    public static class OnOpenFailureEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            throw new IllegalStateException("onOpen failure triggered by test");
        }
    }


    public static class OnOpenAndOnErrorFailureEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            throw new IllegalStateException("onOpen failure triggered by test");
        }

        @Override
        public void onError(Session session, Throwable throwable) {
            throw new IllegalStateException("onError failure triggered by test");
        }
    }


    public static class OnOpenCloseThenFailureEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            try {
                // Starts the close process. The closing handshake is never completed since onOpen then fails.
                session.close();
            } catch (IOException ioe) {
                throw new IllegalStateException(ioe);
            }
            throw new IllegalStateException("onOpen failure triggered by test");
        }
    }


    public static class OnOpenFailureConfig extends TesterEndpointConfig {

        public static final String PATH = "/onOpenFailure";

        @Override
        protected ServerEndpointConfig getServerEndpointConfig() {
            return ServerEndpointConfig.Builder.create(OnOpenFailureEndpoint.class, PATH)
                    .encoders(List.of(TesterEncoder.class)).build();
        }
    }


    public static class OnOpenAndOnErrorFailureConfig extends TesterEndpointConfig {

        public static final String PATH = "/onOpenAndOnErrorFailure";

        @Override
        protected ServerEndpointConfig getServerEndpointConfig() {
            return ServerEndpointConfig.Builder.create(OnOpenAndOnErrorFailureEndpoint.class, PATH)
                    .encoders(List.of(TesterEncoder.class)).build();
        }
    }


    public static class OnOpenCloseThenFailureConfig extends TesterEndpointConfig {

        public static final String PATH = "/onOpenCloseThenFailure";

        @Override
        protected ServerEndpointConfig getServerEndpointConfig() {
            return ServerEndpointConfig.Builder.create(OnOpenCloseThenFailureEndpoint.class, PATH)
                    .encoders(List.of(TesterEncoder.class)).build();
        }
    }


    @ServerEndpoint(PojoConfig.PATH)
    public static class PojoEndpoint {

        @OnMessage
        public String onMessage(String message) {
            return message;
        }
    }


    public static class PojoConfig extends TesterEndpointConfig {

        public static final String PATH = "/pojo";

        @Override
        protected Class<?> getEndpointClass() {
            return PojoEndpoint.class;
        }
    }
}
