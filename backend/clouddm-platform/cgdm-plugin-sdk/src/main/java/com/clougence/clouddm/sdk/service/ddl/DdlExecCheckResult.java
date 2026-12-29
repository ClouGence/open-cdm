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
package com.clougence.clouddm.sdk.service.ddl;

import lombok.Getter;

/**
 * Outcome of one pre-execution check item. {@code message} is already localized for the operator.
 */
@Getter
public class DdlExecCheckResult {

    private final boolean passed;

    private final boolean warning;

    private final String  message;

    private DdlExecCheckResult(boolean passed, boolean warning, String message){
        this.warning = warning;
        this.passed = passed;
        this.message = message;
    }

    public static DdlExecCheckResult pass(String message) {
        return new DdlExecCheckResult(true, false, message);
    }

    public static DdlExecCheckResult warn(String message) {
        return new DdlExecCheckResult(true, true, message);
    }

    public static DdlExecCheckResult fail(String message) {
        return new DdlExecCheckResult(false, false, message);
    }
}
