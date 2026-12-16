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

import static org.junit.Assert.*;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.*;

import com.clougence.clouddm.sdk.DsPlugin;
import com.clougence.clouddm.sdk.Plugin;
import com.clougence.clouddm.sdk.PluginType;
import com.clougence.sql.loader.SqlPluginScanFixture;
import com.clougence.utils.loader.providers.JarResourceLoader;

public class PluginLoadHelperTest {

    @Rule
    public TemporaryFolder temporaryFolder = new TemporaryFolder();

    @Test
    public void shouldDiscoverSqlPluginsOutsideClouddmPackage() throws Exception {
        String classResource = SqlPluginScanFixture.class.getName().replace('.', '/') + ".class";
        File pluginJar = temporaryFolder.newFile("sql-plugin.jar");
        try (JarOutputStream output = new JarOutputStream(Files.newOutputStream(pluginJar.toPath()));
                InputStream input = SqlPluginScanFixture.class.getClassLoader().getResourceAsStream(classResource)) {
            output.putNextEntry(new JarEntry(classResource));
            input.transferTo(output);
            output.closeEntry();
        }

        Set<String> pluginClasses;
        try (JarResourceLoader resourceLoader = new JarResourceLoader(pluginJar)) {
            pluginClasses = PluginLoadHelper.scanPluginClasses(resourceLoader);
        }

        assertTrue(pluginClasses.contains(SqlPluginScanFixture.class.getName()));
    }

    @Test
    public void readsCommercialTypeWithoutLoadingThePlugin() throws Exception {
        assertEquals(PluginType.CONSOLE, CommercialPluginInspector.inspect(packagePlugin(null)).getPluginType());
        assertEquals(PluginType.SIDECAR, CommercialPluginInspector.inspect(packagePlugin("SIDECAR")).getPluginType());
        assertEquals(PluginType.ALL, CommercialPluginInspector.inspect(packagePlugin("ALL")).getPluginType());
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsUnknownType() throws Exception {
        CommercialPluginInspector.inspect(packagePlugin("UNKNOWN"));
    }

    @Test
    public void isolatesPlusDirectoryAndParsesManagedNamesWithoutRegex() throws Exception {
        File pluginsDir = temporaryFolder.newFolder("plugins");
        File plusDir = new File(pluginsDir, CommercialPluginInstaller.PLUS_DIR_NAME);
        assertTrue(plusDir.mkdirs());

        File jar = packagePlugin("CONSOLE");
        File plusJar = new File(plusDir, "plugin-12-v34-0123456789ab.jar");
        Files.copy(jar.toPath(), plusJar.toPath());

        try {
            PluginLoadHelper.loadPlugins(getClass().getClassLoader(), pluginsDir, plusDir);
        } catch (NoClassDefFoundError ignored) {
            // SchemaFramework.install needs optional runtime dependencies absent from this module's test classpath.
        }

        List<PluginLoadResult> results = PluginManager.getPluginLoadResults();
        assertEquals(1, results.size());
        assertEquals(plusJar.toPath().toAbsolutePath().normalize(), Path.of(results.get(0).sourcePath()).toAbsolutePath().normalize());

        String previousHome = System.getProperty("app.data");
        System.setProperty("app.data", temporaryFolder.getRoot().getAbsolutePath());
        try {
            CommercialPluginInstaller installer = new CommercialPluginInstaller();
            Path managed = installer.resolveTarget("12", "34", "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef");
            assertEquals(plusJar.toPath().toAbsolutePath().normalize(), managed);
            assertTrue(installer.isManaged(managed));
            assertFalse(installer.isManaged(jar.toPath().toAbsolutePath().normalize()));
            assertEquals("12", installer.workerPluginId(managed));
            assertEquals(Long.valueOf(34L), installer.workerVersion(managed));
            assertEquals("0123456789ab", installer.workerShaPrefix(managed));
        } finally {
            if (previousHome == null) {
                System.clearProperty("app.data");
            } else {
                System.setProperty("app.data", previousHome);
            }
        }
    }

    private File packagePlugin(String type) throws Exception {
        String entry = Type.getInternalName(SqlPluginScanFixture.class);
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, entry, null, "java/lang/Object", new String[] { Type.getInternalName(DsPlugin.class) });
        AnnotationVisitor annotation = writer.visitAnnotation(Type.getDescriptor(Plugin.class), true);
        annotation.visit("name", "Commercial plugin");
        if (type != null) {
            annotation.visitEnum("type", Type.getDescriptor(PluginType.class), type);
        }

        annotation.visitEnd();
        MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        writer.visitEnd();
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        manifest.getMainAttributes().putValue("Implementation-Version", "1.0");
        manifest.getMainAttributes().putValue("CloudDM-SDK-Version", "4.9.0");
        File file = temporaryFolder.newFile("plugin-" + System.nanoTime() + ".jar");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(file.toPath()), manifest)) {
            jar.putNextEntry(new JarEntry(entry + ".class"));
            jar.write(writer.toByteArray());
            jar.closeEntry();
        }
        return file;
    }
}
