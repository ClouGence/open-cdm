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
package com.clougence.sql.snowflake.analysis.sysobj;

import com.clougence.clouddm.sdk.sql.analysis.behavior.BehaviorAction;
import com.clougence.clouddm.sdk.sql.analysis.behavior.TargetType;
import com.clougence.sql.common.analysis.sysobj.AbstractSysObjectRegistrySpi;
import com.clougence.sql.snowflake.SfSqlEngineSpi;
import com.clougence.sql.snowflake.analysis.reference.SfResourceRegistry;
import com.clougence.sql.snowflake.parser.SnowflakeVersion;

/** Snowflake system objects exempt from user-object authorization. */
public final class SfSysObjectRegistrySpi extends AbstractSysObjectRegistrySpi {

    private final SfResourceRegistry resources = SfResourceRegistry.instance();

    @Override
    public String name() {
        return SfSqlEngineSpi.NAME;
    }

    @Override
    protected boolean isRegisteredResource(BehaviorAction action, TargetType targetType, String catalog, String schema, String objectName, String databaseVersion) {
        if (targetType == TargetType.Function) {
            if (action != BehaviorAction.CALL || catalog != null || schema != null) {
                return false;
            }
            SnowflakeVersion release = SnowflakeVersion.parse(databaseVersion);
            return resources.isOrdinaryFunction(objectName, release);
        }
        return (targetType == TargetType.Table || targetType == TargetType.View) && action == BehaviorAction.READ && resources.isSystemSchema(schema);
    }
}
