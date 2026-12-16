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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Set;

import com.clougence.clouddm.api.common.GlobalConfUtils;
import com.clougence.clouddm.api.console.plugin.PluginPackageDTO;
import com.clougence.clouddm.sdk.PluginType;

/** Commercial plugins live in a dedicated subdirectory isolated from manual plugins. */
public class CommercialPluginInstaller {

    public static final String PLUS_DIR_NAME = "plus";

    private final Path         directory     = Paths.get(GlobalConfUtils.getAppDataHome(), "plugins", PLUS_DIR_NAME).toAbsolutePath().normalize();

    public Path getDirectory() { return directory; }

    public boolean isManaged(Path path) {
        return directory.equals(path.getParent()) && path.getFileName().toString().endsWith(".jar");
    }

    public Long workerVersion(Path path) {
        String[] parts = parseManaged(path);
        return parts == null ? null : Long.valueOf(parts[2].substring(1));
    }

    public String workerPluginId(Path path) {
        String[] parts = parseManaged(path);
        return parts == null ? null : parts[1];
    }

    public String workerShaPrefix(Path path) {
        String[] parts = parseManaged(path);
        return parts == null ? null : parts[3];
    }

    public Path resolveTarget(String pluginId, String versionId, String sha256) {
        if (!isHex(sha256, 64)) {
            throw new IllegalArgumentException("Invalid plugin digest");
        }
        return directory.resolve("plugin-" + pluginId + "-v" + versionId + "-" + sha256.substring(0, 12) + ".jar");
    }

    public Path target(PluginPackageDTO pkg) {
        return resolveTarget(String.valueOf(pkg.getPluginId()), String.valueOf(pkg.getVersionId()), pkg.getFileSha256());
    }

    public boolean isDigits(String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    public boolean isHex(String value, int expectedLength) {
        if (value == null || value.length() != expectedLength) {
            return false;
        }

        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean valid = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!valid) {
                return false;
            }
        }
        return true;
    }

    private String[] parseManaged(Path path) {
        if (!isManaged(path)) {
            return null;
        }

        String name = path.getFileName().toString();
        String base = name.substring(0, name.length() - ".jar".length());
        String[] parts = base.split("-");
        if (parts.length != 4 || !"plugin".equals(parts[0]) || !parts[2].startsWith("v") || !isHex(parts[3], 12)) {
            return null;
        }

        if (!isDigits(parts[1]) || !isDigits(parts[2].substring(1))) {
            return null;
        }
        return parts;
    }

    public String digest(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream stream = new DigestInputStream(Files.newInputStream(file), md)) {
                stream.transferTo(OutputStream.nullOutputStream());
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean matches(Path path, PluginPackageDTO pkg) throws IOException {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) == pkg.getFileSize() && digest(path).equals(pkg.getFileSha256());
    }

    public void verify(Path file, PluginPackageDTO pkg, PluginType role) throws IOException {
        if (!matches(file, pkg)) {
            throw new IOException("Plugin size or SHA-256 mismatch");
        }

        CommercialPluginMetadata metadata = CommercialPluginInspector.inspect(file.toFile());
        if (!metadata.getPluginKey().equals(pkg.getPluginKey()) || !metadata.getVersion().equals(pkg.getPluginVersion())
            || !GlobalConfUtils.getAppVersion().equals(metadata.getSdkVersion()) || !metadata.getSdkVersion().equals(pkg.getSdkVersion())
            || !metadata.getPluginType().includes(role)) {
            throw new IOException("Incompatible plugin metadata or SDK version");
        }
    }

    public void publish(Path source, Path destination) throws IOException {
        Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    public void removeObsolete(Set<Path> expected) throws IOException {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                if (isManaged(entry) && !expected.contains(entry)) {
                    Files.delete(entry);
                }
            }
        }
    }
}
