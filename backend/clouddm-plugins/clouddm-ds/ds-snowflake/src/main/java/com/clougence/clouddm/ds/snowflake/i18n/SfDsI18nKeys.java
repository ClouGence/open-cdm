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
package com.clougence.clouddm.ds.snowflake.i18n;

import com.clougence.utils.i18n.I18nResource;

@I18nResource("/META-INF/clougence/i18n/sf-ds")
public interface SfDsI18nKeys {

    String PLUGIN_NAME_SNOWFLAKE                    = "PLUGIN_NAME_SNOWFLAKE";
    String SF_SCRIPT_UNSUPPORTED                    = "SF_SCRIPT_UNSUPPORTED";
    String SF_EXAMPLE_SESSION_INFO                  = "SF_EXAMPLE_SESSION_INFO";
    String SF_EXAMPLE_CREATE_TABLE                  = "SF_EXAMPLE_CREATE_TABLE";
    String SF_EXAMPLE_JSON_FLATTEN                  = "SF_EXAMPLE_JSON_FLATTEN";
    String SF_EXAMPLE_EXPLAIN_JSON                  = "SF_EXAMPLE_EXPLAIN_JSON";
    String SF_DATA_EDITOR_TABLE_READ_ONLY           = "SF_DATA_EDITOR_TABLE_READ_ONLY";
    String SF_DATA_EDITOR_PAGE_RANGE_INVALID        = "SF_DATA_EDITOR_PAGE_RANGE_INVALID";
    String SF_DATA_EDITOR_COLUMN_UNKNOWN            = "SF_DATA_EDITOR_COLUMN_UNKNOWN";
    String SF_DATA_EDITOR_COLUMN_READ_ONLY          = "SF_DATA_EDITOR_COLUMN_READ_ONLY";
    String SF_DATA_EDITOR_NO_INSERT_COLUMN          = "SF_DATA_EDITOR_NO_INSERT_COLUMN";
    String SF_DATA_EDITOR_NO_UPDATE_COLUMN          = "SF_DATA_EDITOR_NO_UPDATE_COLUMN";
    String SF_DATA_EDITOR_ROW_KEY_REQUIRED          = "SF_DATA_EDITOR_ROW_KEY_REQUIRED";
    String SF_DATA_EDITOR_ROW_KEY_MISSING           = "SF_DATA_EDITOR_ROW_KEY_MISSING";
    String SF_DATA_EDITOR_VALUE_INVALID             = "SF_DATA_EDITOR_VALUE_INVALID";
    String SF_DATA_EDITOR_ROW_NOT_UNIQUE_OR_MISSING = "SF_DATA_EDITOR_ROW_NOT_UNIQUE_OR_MISSING";
    String SF_DATA_EDITOR_AFFECTED_ROWS_UNEXPECTED  = "SF_DATA_EDITOR_AFFECTED_ROWS_UNEXPECTED";
}
