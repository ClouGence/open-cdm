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
package com.clougence.clouddm.console.web.component.cluster.model;

/**
 * Internal peer-to-peer cluster dispatch actions handled by {@code ConsoleInternalController#dispatch}.
 */
public enum ConsoleInternalAction {
    /** Forward a pause or cancel command to the Console node owning an async execution task. */
    CONTROL_TASK,
    /** Push a WebSocket user notification (async task, export, or driver download event) to a peer Console node. */
    DELIVER_USER_EVENT,
    /** Trigger a graceful local restart on the target Console node (e.g., to apply commercial plugin changes). */
    RESTART_CONSOLE
}
