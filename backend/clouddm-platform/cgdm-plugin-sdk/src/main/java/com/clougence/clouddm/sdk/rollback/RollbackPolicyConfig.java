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
package com.clougence.clouddm.sdk.rollback;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import lombok.Getter;

@Getter
@JsonIgnoreProperties(ignoreUnknown = true)
public class RollbackPolicyConfig {

    public static final int DEFAULT_MAX_PAYLOAD_MB = 500;

    public static final int DEFAULT_TTL_HOURS      = 168;

    private final int       maxPayloadMb;

    private final int       ttlHours;

    public RollbackPolicyConfig(){
        this(DEFAULT_MAX_PAYLOAD_MB, DEFAULT_TTL_HOURS);
    }

    @JsonCreator
    public RollbackPolicyConfig(@JsonProperty(value = "maxPayloadMb", required = true) int maxPayloadMb, //
                                @JsonProperty(value = "ttlHours", required = true) int ttlHours){
        if (maxPayloadMb <= 0 || ttlHours <= 0) {
            throw new IllegalArgumentException("Rollback backup requires a positive size limit and a positive retention period.");
        }

        this.maxPayloadMb = maxPayloadMb;
        this.ttlHours = ttlHours;
    }
}
