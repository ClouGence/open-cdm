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
package com.clougence.clouddm.api.console.autoexec;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.sdk.execute.dsconf.capability.StreamLoadProperties;
import com.clougence.utils.HostAndPort;

public record StreamLoadTarget(URI origin, String fingerprint, String catalog, String database, String table) {
    public static boolean supports(DataSourceType type) {
        return type == DataSourceType.Doris || type == DataSourceType.SelectDB || type == DataSourceType.StarRocks;
    }

    public static boolean supportsIdentifier(String name) {
        return name != null && name.matches("[a-zA-Z0-9_$-]+");
    }

    public static StreamLoadTarget resolve(DataSourceConfig config, List<String> levels, String table) {
        DataSourceType type = config.getDataSourceType();
        String catalog = type == DataSourceType.StarRocks ? "default_catalog" : "internal";
        if (!supports(type) || !(config instanceof StreamLoadProperties properties) || levels.size() != 2 || !catalog.equals(levels.get(0)) || !supportsIdentifier(levels.get(1))
            || !supportsIdentifier(table) || Boolean.TRUE.equals(config.getReadOnly()) || Boolean.TRUE.equals(config.getSshProxyEnabled()) || config.getUserName() == null
            || config.getUserName().isBlank() || config.getUserName().contains(":")) {
            throw new IllegalArgumentException("Invalid Stream Load target");
        }
        int port = properties.getStreamLoadPort() == null ? 8030 : properties.getStreamLoadPort();
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("Invalid Stream Load port");
        }
        String scheme = Boolean.TRUE.equals(properties.getStreamLoadHttps()) ? "https" : "http";
        try {
            String host = HostAndPort.parse(config.getHost()).getHost();
            URI origin = new URI(scheme, null, host, port, null, null, null);
            if (origin.getHost() == null || origin.getRawUserInfo() != null || origin.getPort() != port || !origin.getRawPath().isEmpty()) {
                throw new IllegalArgumentException("Invalid Stream Load host");
            }
            String identity = type.name() + "\n" + origin + "\n" + config.getHost() + "\n" + config.getUserName();
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));
            return new StreamLoadTarget(origin, HexFormat.of().formatHex(hash), catalog, levels.get(1), table);
        } catch (URISyntaxException | NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("Invalid Stream Load configuration", e);
        }
    }
}
