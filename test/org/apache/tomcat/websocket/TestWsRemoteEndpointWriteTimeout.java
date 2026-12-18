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

import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.net.SocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.CompletionHandler;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.websocket.ClientEndpointConfig;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Extension;
import jakarta.websocket.SendResult;
import jakarta.websocket.Session;

import org.junit.Assert;
import org.junit.Test;

/*
 * Tests that the write timeout applies to the complete message rather than to each individual network write. A peer
 * that reads slowly must not be able to keep a message write in progress for longer than the write timeout.
 */
public class TestWsRemoteEndpointWriteTimeout {

    private static final long TIMEOUT_MS = 1000;
    private static final long WRITE_DELAY_MS = 250;
    // Each part of the message requires at least one network write
    private static final int MESSAGE_PARTS = 16;
    private static final int MESSAGE_SIZE = MESSAGE_PARTS * Constants.DEFAULT_BUFFER_SIZE;


    @Test
    public void testAsyncBinaryMessage() throws Exception {
        SlowChannel channel = new SlowChannel();
        WsRemoteEndpointImplClient remoteEndpoint = createRemoteEndpoint(channel);

        CompletableFuture<SendResult> result = new CompletableFuture<>();
        remoteEndpoint.sendBytesByCompletion(ByteBuffer.wrap(new byte[MESSAGE_SIZE]), result::complete);

        SendResult sendResult = result.get(30, TimeUnit.SECONDS);
        Assert.assertFalse(sendResult.isOK());
        Assert.assertTrue(channel.getWriteCount() < MESSAGE_PARTS);
    }


    @Test
    public void testAsyncTextMessage() throws Exception {
        SlowChannel channel = new SlowChannel();
        WsRemoteEndpointImplClient remoteEndpoint = createRemoteEndpoint(channel);

        char[] text = new char[MESSAGE_SIZE];
        Arrays.fill(text, 'a');

        CompletableFuture<SendResult> result = new CompletableFuture<>();
        remoteEndpoint.sendStringByCompletion(new String(text), result::complete);

        SendResult sendResult = result.get(30, TimeUnit.SECONDS);
        Assert.assertFalse(sendResult.isOK());
        Assert.assertTrue(channel.getWriteCount() < MESSAGE_PARTS);
    }


    @Test
    public void testBlockingSendStream() throws Exception {
        SlowChannel channel = new SlowChannel();
        WsRemoteEndpointImplClient remoteEndpoint = createRemoteEndpoint(channel);

        byte[] data = new byte[Constants.DEFAULT_BUFFER_SIZE];
        boolean failed = false;
        try (OutputStream os = remoteEndpoint.getSendStream()) {
            for (int i = 0; i < MESSAGE_PARTS; i++) {
                os.write(data);
            }
        } catch (IOException ioe) {
            failed = true;
        }
        Assert.assertTrue(failed);
        Assert.assertTrue(channel.getWriteCount() < MESSAGE_PARTS);
    }


    @Test
    public void testBlockingSendWriter() throws Exception {
        SlowChannel channel = new SlowChannel();
        WsRemoteEndpointImplClient remoteEndpoint = createRemoteEndpoint(channel);

        char[] data = new char[Constants.DEFAULT_BUFFER_SIZE];
        Arrays.fill(data, 'a');
        boolean failed = false;
        try (Writer w = remoteEndpoint.getSendWriter()) {
            for (int i = 0; i < MESSAGE_PARTS; i++) {
                w.write(data);
            }
        } catch (IOException ioe) {
            failed = true;
        }
        Assert.assertTrue(failed);
        Assert.assertTrue(channel.getWriteCount() < MESSAGE_PARTS);
    }


    private static WsRemoteEndpointImplClient createRemoteEndpoint(AsyncChannelWrapper channel) throws Exception {
        WsRemoteEndpointImplClient remoteEndpoint = new WsRemoteEndpointImplClient(channel);
        remoteEndpoint.setTransformation(new TesterTransformation());
        List<Extension> extensions = Collections.emptyList();
        WsSession wsSession = new WsSession(new EndpointHolder(new TesterEndpoint()), remoteEndpoint,
                new WsWebSocketContainer(), extensions, null, Collections.emptyMap(), false,
                ClientEndpointConfig.Builder.create().build());
        remoteEndpoint.setSendTimeout(TIMEOUT_MS);
        wsSession.getUserProperties().put(Constants.BLOCKING_SEND_TIMEOUT_PROPERTY, Long.valueOf(TIMEOUT_MS));
        return remoteEndpoint;
    }


    /*
     * Simulates a peer that reads slowly. Every network write completes but takes a significant fraction of the write
     * timeout to do so.
     */
    private static class SlowChannel implements AsyncChannelWrapper {

        private final AtomicInteger writeCount = new AtomicInteger();

        int getWriteCount() {
            return writeCount.get();
        }

        @Override
        public Future<Integer> read(ByteBuffer dst) {
            return new CompletableFuture<>();
        }

        @Override
        public <B, A extends B> void read(ByteBuffer dst, A attachment, CompletionHandler<Integer,B> handler) {
            // NO-OP
        }

        @Override
        public Future<Integer> write(ByteBuffer src) {
            try {
                Thread.sleep(WRITE_DELAY_MS);
            } catch (InterruptedException e) {
                return CompletableFuture.failedFuture(e);
            }
            writeCount.incrementAndGet();
            int written = src.remaining();
            src.position(src.limit());
            return CompletableFuture.completedFuture(Integer.valueOf(written));
        }

        @Override
        public <B, A extends B> void write(ByteBuffer[] srcs, int offset, int length, long timeout, TimeUnit unit,
                A attachment, CompletionHandler<Long,B> handler) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void close() {
            // NO-OP
        }

        @Override
        public Future<Void> handshake() {
            return CompletableFuture.completedFuture(null);
        }

        @Override
        public SocketAddress getLocalAddress() {
            return null;
        }
    }


    public static class TesterEndpoint extends Endpoint {

        @Override
        public void onOpen(Session session, EndpointConfig config) {
            // NO-OP
        }
    }


    /*
     * Pass-through transformation.
     */
    private static class TesterTransformation implements Transformation {

        @Override
        public boolean validateRsvBits(int i) {
            return false;
        }

        @Override
        public boolean validateRsv(int rsv, byte opCode) {
            return false;
        }

        @Override
        public void setNext(Transformation t) {
        }

        @Override
        public List<MessagePart> sendMessagePart(List<MessagePart> messageParts) {
            return messageParts;
        }

        @Override
        public TransformationResult getMoreData(byte opCode, boolean fin, int rsv, ByteBuffer dest) {
            return TransformationResult.UNDERFLOW;
        }

        @Override
        public Extension getExtensionResponse() {
            return null;
        }

        @Override
        public void close() {
        }
    }
}
