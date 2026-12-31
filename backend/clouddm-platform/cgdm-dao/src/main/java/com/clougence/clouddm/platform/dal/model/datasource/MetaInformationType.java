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
package com.clougence.clouddm.platform.dal.model.datasource;

import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.StringUtils;

import lombok.Getter;

@Getter
public enum MetaInformationType {

    ETable("ETable"),
    // for rdb
    TableDetail(UmiTypes.Table.getTypeName()),
    TableList(UmiTypes.Table.getTypeName() + "List"),
    ViewDetail(UmiTypes.View.getTypeName()),
    ViewList(UmiTypes.View.getTypeName() + "List"),
    FunctionDetail(UmiTypes.Function.getTypeName()),
    FunctionList(UmiTypes.Function.getTypeName() + "List"),
    ProcedureDetail(UmiTypes.Procedure.getTypeName()),
    ProcedureList(UmiTypes.Procedure.getTypeName() + "List"),
    SequenceDetail(UmiTypes.Sequence.getTypeName()),
    SequenceList(UmiTypes.Sequence.getTypeName() + "List"),
    RoleDetail(UmiTypes.ROLE.getTypeName()),
    RoleList(UmiTypes.ROLE.getTypeName() + "List"),
    UserDetail(UmiTypes.USER.getTypeName()),
    UserList(UmiTypes.USER.getTypeName() + "List"),
    TablespaceDetail(UmiTypes.TABLESPACE.getTypeName()),
    TablespaceList(UmiTypes.TABLESPACE.getTypeName() + "List"),
    SynonymDetail(UmiTypes.Synonym.getTypeName()),
    SynonymList(UmiTypes.Synonym.getTypeName() + "List"),
    DbLinkDetail(UmiTypes.DBLink.getTypeName()),
    DbLinkList(UmiTypes.DBLink.getTypeName() + "List"),
    JobDetail(UmiTypes.Job.getTypeName()),
    JobList(UmiTypes.Job.getTypeName() + "List"),
    ScheduleJobDetail(UmiTypes.ScheduleJob.getTypeName()),
    ScheduleJobList(UmiTypes.ScheduleJob.getTypeName() + "List"),
    MaterializedDetail(UmiTypes.Materialized.getTypeName()),
    MaterializedList(UmiTypes.Materialized.getTypeName() + "List"),
    SchemaDetail(UmiTypes.Schema.getTypeName()),
    SchemaList(UmiTypes.Schema.getTypeName() + "List"),
    CatalogDetail(UmiTypes.Catalog.getTypeName()),
    CatalogList(UmiTypes.Catalog.getTypeName() + "List"),
    TriggerDetail(UmiTypes.Trigger.getTypeName()),
    TriggerList(UmiTypes.Trigger.getTypeName() + "List"),
    ExternalCatalogDetail(UmiTypes.ExternalCatalog.getTypeName()),
    ExternalCatalogList(UmiTypes.ExternalCatalog.getTypeName() + "List"),
    ExternalSchemaDetail(UmiTypes.ExternalSchema.getTypeName()),
    ExternalSchemaList(UmiTypes.ExternalSchema.getTypeName() + "List"),
    ExternalTableDetail(UmiTypes.ExternalTable.getTypeName()),
    ExternalTableList(UmiTypes.ExternalTable.getTypeName() + "List"),
    DeviceDetail(UmiTypes.Device.getTypeName()),
    DeviceList(UmiTypes.Device.getTypeName() + "List"),
    TimeseriesDetail(UmiTypes.Timeseries.getTypeName()),
    TimeseriesList(UmiTypes.Timeseries.getTypeName() + "List"),
    // for mq
    TopicDetail(UmiTypes.Topic.getTypeName()),
    TopicList(UmiTypes.Topic.getTypeName() + "List"),
    // for cache
    KeyDetail(UmiTypes.Key.getTypeName()),
    KeyList(UmiTypes.Key.getTypeName() + "List"),;

    private final String typeName;

    MetaInformationType(String typeName){
        this.typeName = typeName;
    }

    public static MetaInformationType valueOfCode(String code) {
        if (StringUtils.isBlank(code)) {
            return null;
        }
        for (MetaInformationType rdbUmiTypes : MetaInformationType.values()) {
            if (StringUtils.equalsIgnoreCase(rdbUmiTypes.typeName, code)) {
                return rdbUmiTypes;
            }
        }
        return null;
    }
}
