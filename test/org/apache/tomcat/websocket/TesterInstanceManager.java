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

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.naming.NamingException;

import org.apache.tomcat.SimpleInstanceManager;

/**
 * An {@link org.apache.tomcat.InstanceManager} that records every instance it creates (or registers) and every
 * instance it is asked to destroy so tests can check that the WebSocket implementation releases every instance it
 * obtains from the instance manager.
 */
public class TesterInstanceManager extends SimpleInstanceManager {

    private final List<Object> created = new CopyOnWriteArrayList<>();
    private final List<Object> destroyed = new CopyOnWriteArrayList<>();

    private volatile boolean failRegistration = false;


    /**
     * Configure whether {@link #newInstance(Object)} fails.
     *
     * @param failRegistration {@code true} if the registration of an existing instance should fail
     */
    public void setFailRegistration(boolean failRegistration) {
        this.failRegistration = failRegistration;
    }


    @Override
    public Object newInstance(Class<?> clazz) throws IllegalAccessException, InvocationTargetException,
            NamingException, InstantiationException, NoSuchMethodException {
        return record(super.newInstance(clazz));
    }


    @Override
    public Object newInstance(String className) throws IllegalAccessException, InvocationTargetException,
            NamingException, InstantiationException, ClassNotFoundException, NoSuchMethodException {
        return record(super.newInstance(className));
    }


    @Override
    public Object newInstance(String fqcn, ClassLoader classLoader) throws IllegalAccessException,
            InvocationTargetException, NamingException, InstantiationException, ClassNotFoundException,
            NoSuchMethodException {
        return record(super.newInstance(fqcn, classLoader));
    }


    @Override
    public void newInstance(Object o) throws IllegalAccessException, InvocationTargetException, NamingException {
        if (failRegistration) {
            throw new NamingException("Registration failure triggered by test");
        }
        super.newInstance(o);
        record(o);
    }


    @Override
    public void destroyInstance(Object o) throws IllegalAccessException, InvocationTargetException {
        super.destroyInstance(o);
        destroyed.add(o);
    }


    /**
     * Obtain the instances of the given type that were created or registered with this instance manager.
     *
     * @param type The type of interest
     *
     * @return The instances of the given type
     */
    public List<Object> getCreated(Class<?> type) {
        return filter(created, type);
    }


    /**
     * Obtain the instances of the given type that were passed to {@link #destroyInstance(Object)}.
     *
     * @param type The type of interest
     *
     * @return The instances of the given type
     */
    public List<Object> getDestroyed(Class<?> type) {
        return filter(destroyed, type);
    }


    /**
     * Obtain the instances of the given type that were created or registered with this instance manager but that have
     * not been destroyed.
     *
     * @param type The type of interest
     *
     * @return The instances of the given type that have not been destroyed
     */
    public List<Object> getNotDestroyed(Class<?> type) {
        List<Object> result = new ArrayList<>();
        for (Object o : getCreated(type)) {
            if (!isDestroyed(o)) {
                result.add(o);
            }
        }
        return result;
    }


    /**
     * Has the given instance (compared by identity) been passed to {@link #destroyInstance(Object)}?
     *
     * @param o The instance of interest
     *
     * @return {@code true} if the instance has been destroyed
     */
    public boolean isDestroyed(Object o) {
        for (Object d : destroyed) {
            if (d == o) {
                return true;
            }
        }
        return false;
    }


    private Object record(Object o) {
        created.add(o);
        return o;
    }


    private static List<Object> filter(List<Object> source, Class<?> type) {
        List<Object> result = new ArrayList<>();
        for (Object o : source) {
            if (type.isInstance(o)) {
                result.add(o);
            }
        }
        return result;
    }
}
