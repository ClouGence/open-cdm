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
package com.clougence.clouddm.platform.plugin;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.DsPlugin;
import com.clougence.clouddm.sdk.Plugin;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.utils.StringUtils;
import com.clougence.utils.loader.CgResourceScanner;
import com.clougence.utils.loader.ClassMatcher.ClassInfo;
import com.clougence.utils.loader.ResourceLoader;
import com.clougence.utils.reflect.Annotation;
import com.clougence.utils.reflect.Annotations;

public final class CommercialPluginInspector {

    private static final String MANIFEST_SDK_VERSION_HEADER = "CloudDM-SDK-Version";

    private CommercialPluginInspector(){
    }

    public static CommercialPluginMetadata inspect(File jarFile) throws IOException {
        String version;
        String sdkVersion;
        try (JarFile jar = new JarFile(jarFile)) {
            Manifest manifest = jar.getManifest();
            if (manifest == null) {
                throw new IllegalArgumentException("Plugin JAR is missing META-INF/MANIFEST.MF.");
            }

            Attributes mainAttributes = manifest.getMainAttributes();
            version = StringUtils.trimToNull(mainAttributes.getValue(Attributes.Name.IMPLEMENTATION_VERSION));
            if (version == null) {
                throw new IllegalArgumentException("Plugin MANIFEST.MF is missing Implementation-Version.");
            }

            sdkVersion = StringUtils.trimToNull(mainAttributes.getValue(MANIFEST_SDK_VERSION_HEADER));
            if (sdkVersion == null) {
                throw new IllegalArgumentException("Plugin MANIFEST.MF is missing " + MANIFEST_SDK_VERSION_HEADER + ".");
            }
        }

        try (ResourceLoader loader = PluginLoadHelper.loadPluginsFromJar(jarFile)) {
            Set<String> pluginClasses = PluginLoadHelper.scanPluginClasses(loader);
            if (pluginClasses.isEmpty()) {
                throw new IllegalArgumentException("No @Plugin entry class found under com.clougence package.");
            }

            if (pluginClasses.size() > 1) {
                throw new IllegalArgumentException("Commercial plugin JAR must declare exactly one @Plugin entry class, found: " + pluginClasses.size());
            }

            String pluginClass = pluginClasses.iterator().next();
            String classResource = pluginClass.replace('.', '/') + ".class";
            byte[] classBytes;
            try (InputStream classStream = loader.getResourceAsStream(classResource)) {
                classBytes = classStream.readAllBytes();
            }

            EntryClassVisitor visitor = new EntryClassVisitor();
            new ClassReader(classBytes).accept(visitor, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (!visitor.isPublicConcrete()) {
                throw new IllegalArgumentException("Plugin entry class must be public and concrete: " + pluginClass);
            }

            if (!visitor.hasPublicNoArgConstructor()) {
                throw new IllegalArgumentException("Plugin entry class must provide a public no-arg constructor: " + pluginClass);
            }

            ClassInfo classInfo = new CgResourceScanner(loader).loadClassInfo(pluginClass);
            boolean implementsDsPlugin = Arrays.asList(classInfo.castType).contains(DsPlugin.class.getName());
            if (!implementsDsPlugin) {
                throw new IllegalArgumentException("Plugin entry class must implement DsPlugin: " + pluginClass);
            }

            Annotations annotations = Annotations.ofClass(new ByteArrayInputStream(classBytes));
            Annotation pluginInfo = annotations.getAnnotation(Plugin.class);
            if (pluginInfo == null) {
                throw new IllegalArgumentException("Missing @Plugin annotation on " + pluginClass);
            }

            String pluginName = StringUtils.trimToNull(pluginInfo.getString("name"));
            if (pluginName == null) {
                throw new IllegalArgumentException("@Plugin.name must not be blank on " + pluginClass);
            }

            List<Enum<?>> dsProducts = pluginInfo.getEnumArray("dsProduct", DataSourceType.values());
            if (!dsProducts.isEmpty()) {
                throw new IllegalArgumentException("DataSource plugins are not supported as commercial plugins.");
            }

            String type = StringUtils.trimToNull(pluginInfo.getString("type"));
            PluginType pluginType = type == null ? PluginType.CONSOLE : PluginType.valueOf(type);
            return new CommercialPluginMetadata(pluginClass, pluginName, version, sdkVersion, pluginType);
        }
    }

    private static final class EntryClassVisitor extends ClassVisitor {

        private boolean publicConcrete;

        private boolean publicNoArgConstructor;

        private EntryClassVisitor(){
            super(Opcodes.ASM9);
        }

        @Override
        public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
            boolean isPublic = (access & Opcodes.ACC_PUBLIC) != 0;
            boolean isInterface = (access & Opcodes.ACC_INTERFACE) != 0;
            boolean isAbstract = (access & Opcodes.ACC_ABSTRACT) != 0;
            this.publicConcrete = isPublic && !isInterface && !isAbstract;
            super.visit(version, access, name, signature, superName, interfaces);
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            if ("<init>".equals(name) && "()V".equals(descriptor) && (access & Opcodes.ACC_PUBLIC) != 0) {
                this.publicNoArgConstructor = true;
            }
            return super.visitMethod(access, name, descriptor, signature, exceptions);
        }

        boolean isPublicConcrete() { return publicConcrete; }

        boolean hasPublicNoArgConstructor() {
            return publicNoArgConstructor;
        }
    }
}
