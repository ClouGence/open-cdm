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
package com.clougence.clouddm.ds.mongodb.i18n;

import com.clougence.utils.i18n.I18nResource;

/**
 * only for integration test
 *
 * @author mode create time is 2021/1/12
 **/
@I18nResource("/META-INF/clougence/i18n/mongo-ui-editor-table")
public interface MongoDsI18nKeys {

    String PLUGIN_NAME_MONGODB            = "PLUGIN_NAME_MONGODB";
    String MONGO_COLLECTION_READ_ONLY     = "MONGO_COLLECTION_READ_ONLY";
    String MONGO_ID_REQUIRED              = "MONGO_ID_REQUIRED";
    String MONGO_ID_IMMUTABLE             = "MONGO_ID_IMMUTABLE";
    String MONGO_INVALID_FILTER_JSON      = "MONGO_INVALID_FILTER_JSON";
    String MONGO_INVALID_SORT_JSON        = "MONGO_INVALID_SORT_JSON";
    String MONGO_INVALID_DOCUMENT_JSON    = "MONGO_INVALID_DOCUMENT_JSON";
    String MONGO_NO_UPDATE_FIELD          = "MONGO_NO_UPDATE_FIELD";
    String MONGO_PAGE_RANGE_INVALID       = "MONGO_PAGE_RANGE_INVALID";
    String MONGO_AFFECTED_ROWS_UNEXPECTED = "MONGO_AFFECTED_ROWS_UNEXPECTED";

}
