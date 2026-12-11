/*
 * Copyright 2026 杭州开云集致科技有限公司
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.clougence.drivers.adapter;

import java.util.*;

public class AdapterManager {

    private static final Map<String, String[]>                         propertyGroupBy  = new HashMap<>();
    private static final Map<String, AdapterFactory>                   factoryMap       = new HashMap<>();
    private static final Map<ClassLoader, Map<String, AdapterFactory>> scopedFactoryMap = new IdentityHashMap<>();

    public static void register(ClassLoader cl) {
        if (cl == null) {
            return;
        }
        ServiceLoader<AdapterFactory> loader = ServiceLoader.load(AdapterFactory.class, cl);
        for (AdapterFactory factory : loader) {
            register(cl, factory.getAdapterName(), factory);
        }
    }

    public static void register(String adapter, AdapterFactory factory) {
        if (factory == null) {
            return;
        }
        register(factory.getClass().getClassLoader(), adapter, factory);
    }

    private static void register(ClassLoader cl, String adapter, AdapterFactory factory) {
        if (adapter == null || adapter.trim().isEmpty() || factory == null) {
            return;
        }

        synchronized (factoryMap) {
            if (cl != null) {
                scopedFactoryMap.computeIfAbsent(cl, k -> new HashMap<>()).put(adapter, factory);
            }
            factoryMap.put(adapter, factory);
            Set<String> propertyNameSet = new HashSet<>(Arrays.asList(factory.getPropertyNames()));
            propertyNameSet.add(JdbcDriver.P_SERVER);
            propertyGroupBy.put(adapter, propertyNameSet.toArray(new String[0]));
        }
    }

    public static void unregister(ClassLoader cl) {
        if (cl == null) {
            return;
        }

        synchronized (factoryMap) {
            Map<String, AdapterFactory> removed = scopedFactoryMap.remove(cl);
            if (removed != null) {
                for (Map.Entry<String, AdapterFactory> entry : removed.entrySet()) {
                    if (factoryMap.get(entry.getKey()) == entry.getValue()) {
                        factoryMap.remove(entry.getKey());
                    }
                }
            }
        }
    }

    public static AdapterFactory lookup(String adapter, ClassLoader cl) {
        if (cl != null) {
            AdapterFactory scoped = registeredScopedFactory(adapter, cl);
            if (scoped != null) {
                return scoped;
            }
            register(cl);
            scoped = registeredScopedFactory(adapter, cl);
            if (scoped != null) {
                return scoped;
            }
        }
        AdapterFactory factory = registeredFactory(adapter);
        if (factory != null) {
            return factory;
        }

        throw new UnsupportedOperationException("not found " + adapter + " driver adapter.");
    }

    private static AdapterFactory registeredScopedFactory(String adapter, ClassLoader cl) {
        synchronized (factoryMap) {
            Map<String, AdapterFactory> scoped = scopedFactoryMap.get(cl);
            if (scoped != null) {
                return scoped.get(adapter);
            }
            return null;
        }
    }

    private static AdapterFactory registeredFactory(String adapter) {
        synchronized (factoryMap) {
            return factoryMap.get(adapter);
        }
    }

    public static String[] propertyNames(String adapter, Properties parse, ClassLoader cl) {
        String[] names;
        if (cl != null) {
            AdapterFactory factory = lookup(adapter, cl);
            Set<String> propertyNameSet = new HashSet<>(Arrays.asList(factory.getPropertyNames()));
            propertyNameSet.add(JdbcDriver.P_SERVER);
            names = propertyNameSet.toArray(new String[0]);
        } else {
            synchronized (factoryMap) {
                names = propertyGroupBy.get(adapter);
            }
            if (names == null) {
                AdapterFactory factory = lookup(adapter, null);
                Set<String> propertyNameSet = new HashSet<>(Arrays.asList(factory.getPropertyNames()));
                propertyNameSet.add(JdbcDriver.P_SERVER);
                names = propertyNameSet.toArray(new String[0]);
                synchronized (factoryMap) {
                    propertyGroupBy.put(adapter, names);
                }
            }
        }

        return Arrays.stream(names).filter(parse::containsKey).toArray(String[]::new);
    }
}
