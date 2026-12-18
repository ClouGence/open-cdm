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
package com.clougence.clouddm.console.web.util;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.context.ApplicationContext;

import com.clougence.clouddm.base.metadata.ds.DataSourceConfig;
import com.clougence.clouddm.base.metadata.ds.DataSourceType;
import com.clougence.clouddm.console.web.component.config.RootUserConfig;
import com.clougence.clouddm.console.web.component.dsconfig.DmDsConfigService;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsConfig;
import com.clougence.clouddm.console.web.component.dsconfig.mode.DsLevels;
import com.clougence.clouddm.platform.dal.access.ObjectQueryDao;
import com.clougence.clouddm.platform.dal.access.entry.DsEntry;
import com.clougence.clouddm.platform.dal.model.datasource.DmDsDO;
import com.clougence.clouddm.platform.plugin.PluginManager;
import com.clougence.clouddm.sdk.execute.session.QueryRequest;
import com.clougence.clouddm.sdk.execute.session.ResultLimit;
import com.clougence.clouddm.sdk.execute.session.SessionContextDTO;
import com.clougence.clouddm.sdk.execute.session.SessionSpi;
import com.clougence.clouddm.sdk.service.config.ConsoleConfigService;
import com.clougence.clouddm.sdk.service.secrules.Requester;
import com.clougence.clouddm.sdk.ui.menus.DsMenuType;
import com.clougence.schema.dialect.Dialect;
import com.clougence.schema.umi.struts.UmiTypes;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.StringUtils;
import com.clougence.utils.format.WellKnowFormat;

/**
 * @author mode create time is 2021/1/30
 **/
public class DmDsUtils {

    private static final Map<DataSourceType, SessionSpi> DS_SESSION_SPI_CACHE = new ConcurrentHashMap<>();
    private static final Map<DataSourceType, Dialect>    DS_DIALECT_CACHE     = new ConcurrentHashMap<>();
    private static ObjectQueryDao                        objectQueryDao;
    private static ConsoleConfigService                  consoleService;
    private static DmDsConfigService                     dsConfigService;
    private final static long                            MB_SIZE              = 1024L * 1024L;

    public static void initUtils(ApplicationContext spring) {
        objectQueryDao = spring.getBean(ObjectQueryDao.class);
        consoleService = spring.getBean(ConsoleConfigService.class);
        dsConfigService = spring.getBean(DmDsConfigService.class);
    }

    public static Dialect getDialect(DataSourceType dsType) {
        if (!DS_DIALECT_CACHE.containsKey(dsType)) {
            Dialect dialect = PluginManager.findDsDialect(dsType);
            DS_DIALECT_CACHE.put(dsType, dialect);
        }
        return DS_DIALECT_CACHE.get(dsType);
    }

    public static DsLevels createLevels(DmDsDO dsDO, DsConfig dsSetting, String catalog, String schema) {
        if (dsDO == null) {
            return null;
        }
        List<String> levelsDef = dsSetting.getCategories().getLevels();

        // gen levels
        List<String> levels = new ArrayList<>();
        levels.add(String.valueOf(dsDO.getDsEnvId()));
        levels.add(String.valueOf(dsDO.getId()));
        if (levelsDef.contains(DsMenuType.RdbCatalog.getTypeName())) {
            levels.add(catalog);
        }
        if (levelsDef.contains(DsMenuType.RdbSchema.getTypeName())) {
            levels.add(schema);
        }

        //
        List<UmiTypes> curLevelsDef = new ArrayList<>();
        Map<UmiTypes, Object> curLevelsParam = new HashMap<>();
        for (int i = 2; i < levels.size() && i < levelsDef.size(); i++) {
            UmiTypes umiType = UmiTypes.valueOfCode(levelsDef.get(i));
            curLevelsParam.put(umiType, levels.get(i));
            curLevelsDef.add(umiType);
        }

        List<String> dbLevels = new ArrayList<>(levels.subList(2, levels.size()));
        return new DsLevels(String.valueOf(dsDO.getDsEnvId()), dsDO, levels, dbLevels, curLevelsDef, curLevelsParam);
    }

    public static String currentResourcePath(Map<UmiTypes, Object> levels) {
        return levelsPath(levels, List.of(UmiTypes.Instance, UmiTypes.Catalog, UmiTypes.Schema));
    }

    public static String instanceResourcePath(Map<UmiTypes, Object> levels) {
        return levelsPath(levels, List.of(UmiTypes.Instance));
    }

    public static String normalizeResourcePath(String path) {
        return normalizeResourcePath(path, true);
    }

    public static String normalizeResourcePath(String path, boolean trailingSlash) {
        if (StringUtils.isBlank(path) || "/".equals(path)) {
            return "/";
        }
        String normalized = path.trim();
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            return "/";
        }
        return "/" + normalized + (trailingSlash ? "/" : "");
    }

    public static String buildResourcePath(Collection<?> nodes) {
        return buildResourcePath(nodes, true);
    }

    public static String buildResourcePath(Collection<?> nodes, boolean trailingSlash) {
        if (CollectionUtils.isEmpty(nodes)) {
            return "/";
        }
        String path = nodes.stream().map(StringUtils::toString).filter(StringUtils::isNotBlank).collect(java.util.stream.Collectors.joining("/"));
        return normalizeResourcePath(path, trailingSlash);
    }

    public static String parentResourcePath(String path) {
        String normalized = normalizeResourcePath(path, false);
        int index = normalized.lastIndexOf('/');
        return index <= 0 ? "/" : normalizeResourcePath(normalized.substring(0, index));
    }

    private static String levelsPath(Map<UmiTypes, Object> levels, List<UmiTypes> types) {
        if (levels == null || levels.isEmpty()) {
            return "/";
        }
        List<String> nodes = new ArrayList<>();
        for (UmiTypes type : types) {
            Object value = levels.get(type);
            if (value == null) {
                continue;
            }
            for (String node : StringUtils.toString(value).split("/")) {
                if (StringUtils.isNotBlank(node)) {
                    nodes.add(node);
                }
            }
        }
        return buildResourcePath(nodes);
    }

    public static SessionContextDTO createSessionCtx(DataSourceConfig dsConfig, Map<UmiTypes, Object> levelsParam) {
        Map<String, Object> params = new HashMap<>();
        params.put(SessionSpi.PARAMS_DEFAULT_DB, StringUtils.toString(levelsParam.get(UmiTypes.Catalog)));
        params.put(SessionSpi.PARAMS_DEFAULT_SCHEMA, StringUtils.toString(levelsParam.get(UmiTypes.Schema)));

        SessionSpi spi = DS_SESSION_SPI_CACHE.get(dsConfig.getDataSourceType());
        if (spi == null) {
            spi = PluginManager.findSessionSpi(dsConfig.getDataSourceType());
            DS_SESSION_SPI_CACHE.put(dsConfig.getDataSourceType(), spi);
        }

        return spi.createSessionContext(dsConfig, params);
    }

    public static QueryRequest createRequestCtx(DataSourceConfig dsConfig) {
        SessionSpi spi = DS_SESSION_SPI_CACHE.get(dsConfig.getDataSourceType());
        if (spi == null) {
            spi = PluginManager.findSessionSpi(dsConfig.getDataSourceType());
            DS_SESSION_SPI_CACHE.put(dsConfig.getDataSourceType(), spi);
        }

        return spi.createQueryRequest(dsConfig);
    }

    public static ResultLimit fetchResultLimit(Map<String, String> configMap, Requester requester, DataSourceConfig dsConfig) {
        ResultLimit limit = new ResultLimit();
        if (requester.isOnline()) {
            limit.setFetchRecordCountLimit(safeGetConfSize(configMap.get(RootUserConfig.Fields.onlineMaxRecordCount), 3000));
            limit.setFetchResultSetBytesLimit(safeGetConfSize(configMap.get(RootUserConfig.Fields.onlineMaxResultSetMegaByte), 200) * MB_SIZE);
            limit.setFetchColumnBytesLimit(safeGetConfSize(configMap.get(RootUserConfig.Fields.onlineMaxColumnMegaByte), 4) * MB_SIZE);
            limit.setFetchElementBytesLimit(safeGetConfSize(configMap.get(RootUserConfig.Fields.onlineMaxElementMegaByte), 1) * MB_SIZE);
            limit.setFetchPageSize(30);
            limit.setQueryTimeoutSec(Objects.requireNonNullElse(dsConfig.getOnlineMaxQueryTimeoutSec(), 30));
        } else {
            limit.setFetchRecordCountLimit(safeGetConfSize(configMap.get(RootUserConfig.Fields.taskMaxRecordCount), -1));
            limit.setFetchResultSetBytesLimit(taskBytes(configMap.get(RootUserConfig.Fields.taskMaxResultSetMegaByte), 1024));
            limit.setFetchColumnBytesLimit(taskBytes(configMap.get(RootUserConfig.Fields.taskMaxColumnMegaByte), 4));
            limit.setFetchElementBytesLimit(taskBytes(configMap.get(RootUserConfig.Fields.taskMaxElementMegaByte), 1));
            limit.setFetchPageSize(-1);
            limit.setQueryTimeoutSec(Objects.requireNonNullElse(dsConfig.getExportMaxQueryTimeoutSec(), 300));
        }
        return limit;
    }

    public static int fetchOnlineMaxRecordCount() {
        Map<String, String> configMap = consoleService.fetchSettingsMap(Collections.singletonList(RootUserConfig.Fields.onlineMaxRecordCount));
        return safeGetConfSize(configMap.get(RootUserConfig.Fields.onlineMaxRecordCount), 3000);
    }

    public static void fillRequestConfig(List<QueryRequest> queryList, long dsId) {
        if (CollectionUtils.isEmpty(queryList)) {
            return;
        }

        DsEntry dsEntry = objectQueryDao.queryByDsId(dsId);
        DataSourceConfig dsConfig = dsConfigService.fetchDsConfigFromExists(dsEntry.getDsNumId());
        Map<String, String> configMap = consoleService.fetchSettingsMap(Arrays.asList(//
                RootUserConfig.Fields.defaultColumnDisplayChars, //
                RootUserConfig.Fields.onlineMaxRecordCount,      //
                RootUserConfig.Fields.onlineMaxResultSetMegaByte,//
                RootUserConfig.Fields.onlineMaxColumnMegaByte,   //
                RootUserConfig.Fields.onlineMaxElementMegaByte, //
                RootUserConfig.Fields.taskMaxRecordCount,       //
                RootUserConfig.Fields.taskMaxResultSetMegaByte, //
                RootUserConfig.Fields.taskMaxColumnMegaByte,    //
                RootUserConfig.Fields.taskMaxElementMegaByte)   //
        );

        queryList.forEach(query -> {
            query.setDsId(dsEntry.getDsNumId());
            ResultLimit limit = fetchResultLimit(configMap, query.getRequester(), dsConfig);
            query.getResultConf().setQueryTimeoutSec((int) boundedLimit(limit.getQueryTimeoutSec(), query.getResultConf().getQueryTimeoutSec()));
            query.getResultConf().setFetchRecordCountLimit(boundedLimit(limit.getFetchRecordCountLimit(), query.getResultConf().getFetchRecordCountLimit()));
            query.getResultConf().setFetchResultSetBytesLimit(limit.getFetchResultSetBytesLimit());
            query.getResultConf().setFetchColumnBytesLimit(limit.getFetchColumnBytesLimit());
            query.getResultConf().setFetchElementBytesLimit(limit.getFetchElementBytesLimit());
            query.getResultConf().setFetchPageSize(limit.getFetchPageSize());
            query.getResultConf().setDisplayChars(safeGetConfSize(configMap.get(RootUserConfig.Fields.defaultColumnDisplayChars), 256));
            query.getResultConf().setDataFormat(WellKnowFormat.WKF_DATE10);
            query.getResultConf().setTimeFormat(WellKnowFormat.WKF_TIME24_S9);
            query.getResultConf().setDataTimeFormat(WellKnowFormat.WKF_DATE_TIME24_S9);
            query.getResultConf().setTimeWithZoneFormat(WellKnowFormat.WKF_OFFSET_TIME24_S9);
            query.getResultConf().setDataTimeWithZoneFormat(WellKnowFormat.WKF_OFFSET_DATE_TIME24_S9);
        });
    }

    private static long taskBytes(String value, int defaultMb) {
        int mb = safeGetConfSize(value, defaultMb);
        if (mb == -1) {
            return -1;
        }
        return mb * MB_SIZE;
    }

    private static int safeGetConfSize(String val, int defaultVal) {
        return StringUtils.isBlank(val) ? defaultVal : Integer.parseInt(val);
    }

    private static long boundedLimit(long configured, long requested) {
        if (requested <= 0) {
            return configured;
        }
        return configured > 0 ? Math.min(configured, requested) : requested;
    }
}
