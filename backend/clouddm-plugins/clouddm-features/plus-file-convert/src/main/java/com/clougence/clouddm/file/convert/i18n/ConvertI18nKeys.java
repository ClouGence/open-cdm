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
package com.clougence.clouddm.file.convert.i18n;

import com.clougence.utils.i18n.I18nResource;

@I18nResource("/META-INF/dm/sdk/i18n/convert")
public interface ConvertI18nKeys {

    String PLUGIN_NAME_FILE_CONVERT       = "PLUGIN_NAME_FILE_CONVERT";

    String FORMAT_RESULT_SET_TO_XLSX_DESC = "FORMAT_RESULT_SET_TO_XLSX_DESC";
    String FORMAT_RESULT_SET_TO_JSON_DESC = "FORMAT_RESULT_SET_TO_JSON_DESC";
    String FORMAT_RESULT_SET_TO_SQL_DESC  = "FORMAT_RESULT_SET_TO_SQL_DESC";
    String FORMAT_RESULT_SET_TO_CSV_DESC  = "FORMAT_RESULT_SET_TO_CSV_DESC";
    String XLSX_CROPPED                   = "XLSX_CROPPED";
    String XLSX_MASKED                    = "XLSX_MASKED";
    String XLSX_CROPPED_MASKED            = "XLSX_CROPPED_MASKED";
    String XLSX_COMMENT_LIMIT             = "XLSX_COMMENT_LIMIT";
}
