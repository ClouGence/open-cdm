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

@Getter
public final class McpRequest {

    private final String requestId;
    /** The JSON-RPC request body decoded as UTF-8. */
    private final String body;
    /** The MCP-Protocol-Version HTTP header value, or {@code null} when absent. */
    private final String protocolVersionHeader;
    /** Resolved locale key (such as {@code zh_CN} or {@code en_US}), or {@code null} for plugin default. */
    private final String locale;

    public McpRequest(String requestId, String body, String protocolVersionHeader){
        this(requestId, body, protocolVersionHeader, null);
    }

    public McpRequest(String requestId, String body, String protocolVersionHeader, String locale){
        this.requestId = requestId;
        this.body = body;
        this.protocolVersionHeader = protocolVersionHeader;
        this.locale = locale;
    }
}
