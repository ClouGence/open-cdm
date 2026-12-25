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
package com.clougence.clouddm.sdk.mcp;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The HTTP status, optional JSON-RPC body, and protocol version produced by an MCP plugin. */
@Getter
@RequiredArgsConstructor
public final class McpResponse {

    private final int    statusCode;
    /** The JSON-RPC response body, or {@code null} for empty responses such as 202 Accepted. */
    private final String body;
    /** The negotiated or effective MCP protocol version to echo in the response header, or {@code null} when absent. */
    private final String protocolVersion;
}
