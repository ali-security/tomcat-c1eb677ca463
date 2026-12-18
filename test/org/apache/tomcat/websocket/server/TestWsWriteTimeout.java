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

import org.junit.Assert;
import org.junit.Test;

import org.apache.tomcat.unittest.TesterServletContext;

/*
 * Tests that write timeouts are not lost when several endpoints share the same timeout expiry or when the timeout
 * expiry of a registered endpoint changes.
 */
public class TestWsWriteTimeout {

    private static final long FAR_FUTURE = 100000;


    @Test
    public void testSameTimeoutExpiry() {
        WsServerContainer sc = new WsServerContainer(new TesterServletContext());
        WsWriteTimeout wsWriteTimeout = sc.getTimeout();

        long expiry = System.currentTimeMillis() - 1000;
        TesterEndpoint endpoint1 = new TesterEndpoint(sc, expiry);
        TesterEndpoint endpoint2 = new TesterEndpoint(sc, expiry);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            wsWriteTimeout.backgroundProcess();

            Assert.assertTrue(endpoint1.isTimedOut());
            Assert.assertTrue(endpoint2.isTimedOut());
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    @Test
    public void testSameTimeoutExpiryUnregisterOne() {
        WsServerContainer sc = new WsServerContainer(new TesterServletContext());
        WsWriteTimeout wsWriteTimeout = sc.getTimeout();

        long expiry = System.currentTimeMillis() + FAR_FUTURE;
        TesterEndpoint endpoint1 = new TesterEndpoint(sc, expiry);
        TesterEndpoint endpoint2 = new TesterEndpoint(sc, expiry);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            // The write for the second endpoint completes
            wsWriteTimeout.unregister(endpoint2);

            // The write for the first endpoint does not complete
            endpoint1.setTimeoutExpiry(System.currentTimeMillis() - 1000);

            wsWriteTimeout.backgroundProcess();

            Assert.assertTrue(endpoint1.isTimedOut());
            Assert.assertFalse(endpoint2.isTimedOut());
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    @Test
    public void testTimeoutExpiryChanged() {
        WsServerContainer sc = new WsServerContainer(new TesterServletContext());
        WsWriteTimeout wsWriteTimeout = sc.getTimeout();

        long now = System.currentTimeMillis();
        TesterEndpoint endpoint1 = new TesterEndpoint(sc, now + FAR_FUTURE);
        TesterEndpoint endpoint2 = new TesterEndpoint(sc, now + 2 * FAR_FUTURE);

        try {
            wsWriteTimeout.register(endpoint1);
            wsWriteTimeout.register(endpoint2);

            // The timeout expiry of an already registered endpoint changes (e.g. a new write starts)
            endpoint2.setTimeoutExpiry(System.currentTimeMillis() - 1000);

            wsWriteTimeout.backgroundProcess();

            Assert.assertFalse(endpoint1.isTimedOut());
            Assert.assertTrue(endpoint2.isTimedOut());
        } finally {
            wsWriteTimeout.unregister(endpoint1);
            wsWriteTimeout.unregister(endpoint2);
        }
    }


    private static class TesterEndpoint extends WsRemoteEndpointImplServer {

        private final WsWriteTimeout wsWriteTimeout;
        private volatile long timeoutExpiry;
        private volatile boolean timedOut = false;

        TesterEndpoint(WsServerContainer serverContainer, long timeoutExpiry) {
            super(null, null, serverContainer, null);
            this.wsWriteTimeout = serverContainer.getTimeout();
            this.timeoutExpiry = timeoutExpiry;
        }

        void setTimeoutExpiry(long timeoutExpiry) {
            this.timeoutExpiry = timeoutExpiry;
        }

        boolean isTimedOut() {
            return timedOut;
        }

        @Override
        protected long getTimeoutExpiry() {
            return timeoutExpiry;
        }

        @Override
        protected void onTimeout(boolean useDispatch, long now) {
            if (getTimeoutExpiry() < now) {
                timedOut = true;
                wsWriteTimeout.unregister(this);
            }
        }
    }
}
