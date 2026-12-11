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

    // Keep registrations in order so unscoped JDBC calls use the latest active binding.
    private static final Map<String, List<Map.Entry<ClassLoader, AdapterFactory>>> factories = new HashMap<>();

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

        synchronized (factories) {
            List<Map.Entry<ClassLoader, AdapterFactory>> registrations = factories.computeIfAbsent(adapter, key -> new ArrayList<>());
            registrations.removeIf(entry -> entry.getKey() == cl);
            registrations.add(new AbstractMap.SimpleImmutableEntry<>(cl, factory));
        }
    }

    public static void unregister(ClassLoader cl) {
        if (cl == null) {
            return;
        }

        synchronized (factories) {
            factories.values().removeIf(registrations -> {
                registrations.removeIf(entry -> entry.getKey() == cl);
                return registrations.isEmpty();
            });
        }
    }

    public static AdapterFactory lookup(String adapter, ClassLoader cl) {
        if (cl != null) {
            AdapterFactory scoped = registeredFactory(adapter, cl);
            if (scoped != null) {
                return scoped;
            }
            register(cl);
            scoped = registeredFactory(adapter, cl);
            if (scoped != null) {
                return scoped;
            }
        }
        AdapterFactory factory = registeredFactory(adapter, null);
        if (factory != null) {
            return factory;
        }

        throw new UnsupportedOperationException("not found " + adapter + " driver adapter.");
    }

    private static AdapterFactory registeredFactory(String adapter, ClassLoader cl) {
        synchronized (factories) {
            List<Map.Entry<ClassLoader, AdapterFactory>> registrations = factories.get(adapter);
            if (registrations != null) {
                for (int i = registrations.size() - 1; i >= 0; i--) {
                    Map.Entry<ClassLoader, AdapterFactory> entry = registrations.get(i);
                    if (cl == null || entry.getKey() == cl) {
                        return entry.getValue();
                    }
                }
            }
            return null;
        }
    }

    public static String[] propertyNames(String adapter, Properties parse, ClassLoader cl) {
        AdapterFactory factory = lookup(adapter, cl);
        Set<String> names = new HashSet<>(Arrays.asList(factory.getPropertyNames()));
        names.add(JdbcDriver.P_SERVER);
        return names.stream().filter(parse::containsKey).toArray(String[]::new);
    }
}
