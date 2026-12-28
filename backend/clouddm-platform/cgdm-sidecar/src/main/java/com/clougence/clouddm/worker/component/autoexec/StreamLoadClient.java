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
package com.clougence.clouddm.worker.component.autoexec;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class StreamLoadClient {
    private static final HttpClient   HTTP = HttpClient.newBuilder()
        .version(HttpClient.Version.HTTP_1_1)
        .connectTimeout(Duration.ofSeconds(10))
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();

    private static final ObjectMapper JSON = new ObjectMapper();

    private final URI                 origin;

    private final String              authorization;

    public StreamLoadClient(URI origin, DataSourceConfig config){
        this.origin = origin;
        String user = config.getUserName() + ":" + Objects.toString(config.getPassword(), "");
        authorization = "Basic " + Base64.getEncoder().encodeToString(user.getBytes(StandardCharsets.UTF_8));
    }

    public JsonNode request(Connection connection, String method, String path, Map<String, String> headers, Path payload) throws IOException {
        URI endpoint = origin.resolve(path);
        HttpResponse<byte[]> response = send(endpoint, method, headers, payload);
        if (response.statusCode() == 307) {
            URI backend;
            try {
                URI location = URI.create(response.headers().firstValue("Location").orElseThrow());
                backend = redirect(connection, endpoint, location);
            } catch (SQLException | RuntimeException e) {
                // Location may include credentials. Never log the original URI or parsing exception.
                throw new IOException("Cannot verify Stream Load redirect against SHOW BACKENDS");
            }
            response = send(backend, method, headers, payload);
        }
        if (response.statusCode() != 200) {
            throw new IOException("Stream Load HTTP " + response.statusCode());
        }

        try {
            JsonNode result = JSON.readTree(response.body());
            if (result != null && result.isObject()) {
                return result;
            }
        } catch (IOException e) {
            // Error bodies may echo imported rows.
            throw new IOException("Malformed Stream Load response");
        }
        throw new IOException("Invalid Stream Load result");
    }

    private HttpResponse<byte[]> send(URI uri, String method, Map<String, String> headers, Path payload) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofMinutes(5)).header("Authorization", authorization);
        headers.forEach(request::header);
        if (payload != null) {
            request.expectContinue(true).header("format", "json").header("strip_outer_array", "true").header("strict_mode", "true").header("max_filter_ratio", "0");
        }
        request.method(method, payload == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofFile(payload));
        try {
            return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Stream Load interrupted");
        } catch (IOException e) {
            throw new IOException("Stream Load request failed (" + e.getClass().getSimpleName() + ")");
        }
    }

    private URI redirect(Connection connection, URI endpoint, URI location) throws SQLException, IOException {
        // Only forward credentials to a backend advertised by the authenticated database.
        if (origin.getScheme().equalsIgnoreCase(location.getScheme()) && endpoint.getRawPath().equals(location.getRawPath()) && location.getHost() != null) {
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(15);
                try (ResultSet nodes = statement.executeQuery("SHOW BACKENDS")) {
                    while (nodes.next()) {
                        if (location.getHost().equalsIgnoreCase(nodes.getString(2)) && location.getPort() == nodes.getInt("HttpPort")) {
                            return URI.create(origin.getScheme() + "://" + location.getHost() + ":" + location.getPort() + endpoint.getRawPath());
                        }
                    }
                }
            }
        }
        throw new IOException("Untrusted Stream Load redirect");
    }
}
