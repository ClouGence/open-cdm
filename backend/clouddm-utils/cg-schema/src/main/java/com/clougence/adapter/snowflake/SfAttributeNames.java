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
package com.clougence.adapter.snowflake;

import com.clougence.schema.DsType;
import com.clougence.schema.umi.special.rdb.RdbAttributeNames;
import com.clougence.schema.umi.struts.UmiAttributeNames;

/** Snowflake-specific UMI metadata attribute keys. */
public class SfAttributeNames extends RdbAttributeNames {

    private SfAttributeNames(String name){
        super(DsType.Snowflake.getShortName(), name);
    }

    // catalog / database
    public static final UmiAttributeNames DATABASE_KIND         = new SfAttributeNames("dbKind");
    public static final UmiAttributeNames IS_IMPORTED_DATABASE  = new SfAttributeNames("importedDb");

    // table
    public static final UmiAttributeNames CREATE_TIME           = new SfAttributeNames("ctime");
    public static final UmiAttributeNames TABLE_TYPE            = new SfAttributeNames("tableType");
    public static final UmiAttributeNames CLUSTER_BY            = new SfAttributeNames("clusterBy");
    public static final UmiAttributeNames RETENTION_TIME        = new SfAttributeNames("retention");
    public static final UmiAttributeNames IS_HYBRID             = new SfAttributeNames("hybrid");
    public static final UmiAttributeNames IS_EXTERNAL           = new SfAttributeNames("external");
    public static final UmiAttributeNames IS_DYNAMIC            = new SfAttributeNames("dynamic");
    public static final UmiAttributeNames IS_ICEBERG            = new SfAttributeNames("iceberg");
    public static final UmiAttributeNames CHANGE_TRACKING       = new SfAttributeNames("chgTrack");
    public static final UmiAttributeNames AUTOMATIC_CLUSTERING  = new SfAttributeNames("autoCluster");
    public static final UmiAttributeNames SEARCH_OPTIMIZATION   = new SfAttributeNames("searchOpt");
    public static final UmiAttributeNames OWNER                 = new SfAttributeNames("owner");
    public static final UmiAttributeNames ROW_COUNT             = new SfAttributeNames("rows");
    public static final UmiAttributeNames BYTES                 = new SfAttributeNames("bytes");

    // view
    public static final UmiAttributeNames IS_SECURE             = new SfAttributeNames("secure");
    public static final UmiAttributeNames IS_MATERIALIZED       = new SfAttributeNames("materialized");

    // column
    public static final UmiAttributeNames DATA_TYPE             = new SfAttributeNames("dt");
    public static final UmiAttributeNames COLUMN_TYPE           = new SfAttributeNames("ct");
    public static final UmiAttributeNames CHARACTERS_MAX_LENGTH = new SfAttributeNames("clen");
    public static final UmiAttributeNames BYTES_MAX_LENGTH      = new SfAttributeNames("blen");
    public static final UmiAttributeNames GENERATION_EXPRESSION = new SfAttributeNames("genExpr");
    public static final UmiAttributeNames COLLATE               = new SfAttributeNames("collate");
    public static final UmiAttributeNames VECTOR_ELEMENT_TYPE   = new SfAttributeNames("vecElem");
    public static final UmiAttributeNames VECTOR_DIMENSION      = new SfAttributeNames("vecDim");

    // constraint
    public static final UmiAttributeNames CONSTRAINT_TYPE       = new SfAttributeNames("cont");
    public static final UmiAttributeNames ENFORCED              = new SfAttributeNames("enforced");
    public static final UmiAttributeNames RELY                  = new SfAttributeNames("rely");

    // routine (function / procedure)
    public static final UmiAttributeNames ARGUMENTS_SIGNATURE   = new SfAttributeNames("argsSig");
    public static final UmiAttributeNames RETURN_TYPE           = new SfAttributeNames("retType");
    public static final UmiAttributeNames LANGUAGE              = new SfAttributeNames("lang");
    public static final UmiAttributeNames IS_TABLE_FUNCTION     = new SfAttributeNames("tableFn");
}
