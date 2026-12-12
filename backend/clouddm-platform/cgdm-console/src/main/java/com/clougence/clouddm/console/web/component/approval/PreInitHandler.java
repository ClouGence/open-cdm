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
package com.clougence.clouddm.console.web.component.approval;

import java.io.IOException;
import java.util.Collections;
import java.util.Set;

import com.clougence.clouddm.console.web.component.approval.model.PreInitContext;
import com.clougence.clouddm.platform.dal.model.approval.DmApprovalDO;

/**
 * Handles one kind of analysis during approval pre-initialization.
 *
 * @author clougence
 */
public interface PreInitHandler {

    String taskType();

    int displayOrder();

    boolean supports(DmApprovalDO approval);

    default Set<String> dependsOn() {
        return Collections.emptySet();
    }

    default boolean isBlocking() { return true; }

    boolean handle(PreInitContext context) throws IOException;
}
