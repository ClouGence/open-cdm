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
package com.clougence.clouddm.console.web.service.mcp;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import com.clougence.clouddm.sdk.openapi.OpenApiCaller;
import com.clougence.clouddm.sdk.service.secrules.Requester;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class McpRequestAuthenticator {

    private final List<McpAuthProvider> providers;

    public OpenApiCaller authenticate(HttpServletRequest request) {
        if (this.providers == null || this.providers.isEmpty()) {
            return null;
        }

        for (McpAuthProvider provider : this.providers) {
            Optional<OpenApiCaller> caller = provider.authenticate(request);
            if (caller.isPresent()) {
                OpenApiCaller authenticated = caller.get();
                if (authenticated.requester() == Requester.MCP) {
                    return authenticated;
                }
                return new OpenApiCaller(authenticated.uid(), authenticated.puid(), Requester.MCP);
            }
        }
        return null;
    }
}
