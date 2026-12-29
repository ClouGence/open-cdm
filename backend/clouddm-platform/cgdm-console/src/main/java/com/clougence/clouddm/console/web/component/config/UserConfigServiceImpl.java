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
package com.clougence.clouddm.console.web.component.config;

import java.lang.reflect.Field;
import java.util.*;
import java.util.stream.Collectors;

import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.clougence.clouddm.api.common.crypt.CryptService;
import com.clougence.clouddm.api.common.exception.ErrorMessageException;
import com.clougence.clouddm.api.console.autoexec.ExportSettings;
import com.clougence.clouddm.console.web.global.i18n.DmI18nUtils;
import com.clougence.clouddm.console.web.global.i18n.I18nDmMsgKeys;
import com.clougence.clouddm.console.web.model.fo.UpsertUserConfigFO;
import com.clougence.clouddm.console.web.model.lo.UpsertUserConfigLO;
import com.clougence.clouddm.console.web.model.vo.RdpUserConfigVO;
import com.clougence.clouddm.console.web.util.RdpConvertUtils;
import com.clougence.clouddm.platform.dal.access.AuthDal;
import com.clougence.clouddm.platform.dal.access.SystemDal;
import com.clougence.clouddm.platform.dal.model.auth.DmAuthUserDO;
import com.clougence.clouddm.platform.dal.model.system.DmSysUserConfDO;
import com.clougence.rdp.service.RdpNotifyService;
import com.clougence.rdp.service.model.UserConfigMO;
import com.clougence.utils.CollectionUtils;
import com.clougence.utils.ExceptionUtils;
import com.clougence.utils.StringUtils;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;

/**
 * @author bucketli 2022/1/10 20:28:25
 */
@Service
@Slf4j
public class UserConfigServiceImpl implements UserConfigService {

    private static final Map<String, DdlOption> ONLINE_DDL_OPTIONS                    = onlineDdlDefinitions();
    private static final int                    DEFAULT_LANGUAGE_MAX_REQUESTS         = 8;
    private static final int                    DEFAULT_LANGUAGE_MAX_REQUESTS_BY_USER = 4;
    private static final int                    DEFAULT_LANGUAGE_MAX_REQUEST_KB       = 1024;
    private static final int                    DEFAULT_SQL_FILE_MAX_SIZE             = 20;
    private static final int                    DEFAULT_DML_EXPLAIN_MAX_STATEMENTS    = 100;
    private static final int                    DEFAULT_AI_ANALYSIS_TIMEOUT_SEC       = 90;
    private static final String                 DEFAULT_LANGUAGE                      = "zh_CN";

    @Resource
    private PlatformTransactionManager          txManager;
    @Resource
    @Lazy
    private ProviderConfigRefresh               providerConfig;
    @Resource
    private SystemDal                           systemDal;
    @Resource
    private AuthDal                             authDal;
    @Resource
    private ConsoleConfig                       rdpConfig;
    @Resource
    private List<PluginConfigService<?>>        pluginConfigServices;
    @Resource
    private SqlAuditExportPluginConfigService   sqlAuditExportPluginConfigService;
    @Resource
    @Lazy
    private List<RdpNotifyService>              notifyServices;

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<RdpUserConfigVO> queryUserConfigVosWithNewEntries(String uid) {
        DmAuthUserDO owner = this.authDal.userMapper().queryByUid(uid);
        Map<String, DmSysUserConfDO> configMap = configsByName(this.systemDal.userConfMapper().listByUid(uid));

        List<UserConfigKvDef> defaultConfigs = buildDefaultConfigs(uid, owner);

        Set<String> userConfigBlack;
        if (StringUtils.isNotBlank(this.rdpConfig.getUserConfigBlacklist())) {
            userConfigBlack = Arrays.stream(this.rdpConfig.getUserConfigBlacklist().split(",")).collect(Collectors.toSet());
        } else {
            userConfigBlack = new HashSet<>();
        }

        List<RdpUserConfigVO> resultConfigs = new ArrayList<>();
        for (UserConfigKvDef configDO : defaultConfigs) {
            if (userConfigBlack.contains(configDO.getConfigName())) {
                continue;
            }
            resultConfigs.add(toUserConfigVO(configDO, configMap.get(configDO.getConfigName())));
        }

        this.pluginConfigServices.forEach(service -> service.applyStatus(owner, resultConfigs));
        return resultConfigs;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, RdpUserConfigVO> queryWithNewEntriesAndSpecifiedConfs(String uid, List<String> configNames) {
        DmAuthUserDO owner = this.authDal.userMapper().queryByUid(uid);
        Map<String, DmSysUserConfDO> configMap = configsByName(this.systemDal.userConfMapper().listByUidAndConfigNames(uid, configNames));

        List<UserConfigKvDef> defaultConfigs = buildDefaultConfigs(uid, owner);

        Set<String> userConfigBlack;
        if (StringUtils.isNotBlank(this.rdpConfig.getUserConfigBlacklist())) {
            userConfigBlack = Arrays.stream(this.rdpConfig.getUserConfigBlacklist().split(",")).collect(Collectors.toSet());
        } else {
            userConfigBlack = new HashSet<>();
        }

        Map<String, RdpUserConfigVO> resultConfigs = new HashMap<>();
        for (UserConfigKvDef configDO : defaultConfigs) {
            if (userConfigBlack.contains(configDO.getConfigName())) {
                continue;
            }

            if (!configNames.contains(configDO.getConfigName())) {
                continue;
            }

            resultConfigs.put(configDO.getConfigName(), toUserConfigVO(configDO, configMap.get(configDO.getConfigName())));
        }

        this.pluginConfigServices.forEach(service -> service.applyStatus(owner, resultConfigs.values()));
        return resultConfigs;
    }

    private static RdpUserConfigVO toUserConfigVO(UserConfigKvDef definition, DmSysUserConfDO savedConfig) {
        RdpUserConfigVO config = RdpConvertUtils.convertToUserConfigVO(definition, savedConfig);
        config.setNeedCreated(savedConfig == null);
        return config;
    }

    private static Map<String, DdlOption> onlineDdlDefinitions() {
        Map<String, DdlOption> options = new HashMap<>();
        options.put(RootUserConfig.Fields.onlineDdlChunkSize, new DdlOption("chunkSize", 1000, 10, 100000));
        options.put(RootUserConfig.Fields.onlineDdlCutOverLockTimeoutSeconds, new DdlOption("cutOverLockTimeoutSeconds", 3, 1, 60));
        options.put(RootUserConfig.Fields.onlineDdlCutOverRetries, new DdlOption("cutOverRetries", 5, 1, 100));
        options.put(RootUserConfig.Fields.onlineDdlMaxLagMillis, new DdlOption("maxLagMillis", 1500, 0, Integer.MAX_VALUE));
        return Map.copyOf(options);
    }

    @Override
    public Map<String, Object> onlineDdlOptions(String ownerUid) {
        Map<String, DmSysUserConfDO> saved = configsByName(this.systemDal.userConfMapper().listByUidAndConfigNames(ownerUid, List.copyOf(ONLINE_DDL_OPTIONS.keySet())));
        Map<String, Object> options = new HashMap<>();
        ONLINE_DDL_OPTIONS.forEach((name, option) -> {
            DmSysUserConfDO config = saved.get(name);
            options.put(option.key(), config == null ? option.defaultValue() : option.parse(name, config.getConfigValue()));
        });

        return options;
    }

    private static Map<String, DmSysUserConfDO> configsByName(List<DmSysUserConfDO> configs) {
        Map<String, DmSysUserConfDO> configMap = new HashMap<>();
        for (DmSysUserConfDO config : configs) {
            configMap.put(config.getConfigName(), config);
        }
        return configMap;
    }

    @Override
    public List<UpsertUserConfigLO> upsertConfigValue(String ownerUid, UpsertUserConfigFO config) {
        List<UserConfigMO> configList = new ArrayList<>();
        List<UpsertUserConfigLO> configLOs = new TransactionTemplate(this.txManager).execute(status -> {
            // Serialize saves and their derived updates for this account across Console instances.
            DmAuthUserDO owner = this.authDal.userMapper().lockByUid(ownerUid);
            this.validateConfig(config);
            List<UserConfigKvDef> writableConfigs = new ArrayList<>();
            for (UserConfigKvDef definition : buildDefaultConfigs(ownerUid, owner)) {
                if (!definition.isReadOnly()) {
                    writableConfigs.add(definition);
                }
            }

            return saveConfigValues(ownerUid, writableConfigs, config.getUpdateConfigs(), config.getNeedCreateConfigs(), configList);
        });

        this.providerConfig.notifyUserConfig(ownerUid, configList);
        return configLOs;
    }

    @Override
    @Transactional(rollbackFor = Throwable.class, propagation = Propagation.REQUIRED)
    public List<UpsertUserConfigLO> upsertSqlAuditExportConfig(String ownerUid, UpsertUserConfigFO config, String trustCertificatesPem) {
        DmAuthUserDO owner = this.authDal.userMapper().lockByUid(ownerUid);
        if (!isPrimary(owner)) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.SQL_AUDIT_EXPORT_PRIMARY_ACCOUNT_REQUIRED));
        }

        // This endpoint may write the trust settings that the general endpoint exposes as read-only.
        Map<String, String> values = this.sqlAuditExportPluginConfigService.resolveConfigChanges(ownerUid, config, trustCertificatesPem);
        return saveConfigValues(ownerUid, buildDefaultConfigs(ownerUid, owner), values, Collections.emptyMap(), new ArrayList<>());
    }

    private List<UpsertUserConfigLO> saveConfigValues(String ownerUid, List<UserConfigKvDef> writableConfigs, Map<String, String> updateConfigs, Map<String, String> createConfigs,
                                                      List<UserConfigMO> configList) {
        List<UpsertUserConfigLO> configLOs = new ArrayList<>();
        upsertConfigs(ownerUid, updateConfigs, writableConfigs, configList, configLOs);
        upsertConfigs(ownerUid, createConfigs, writableConfigs, configList, configLOs);

        this.notifyServices.forEach(s -> s.notifyUserConfig(ownerUid, configList));
        return configLOs;
    }

    private void upsertConfigs(String ownerUid, Map<String, String> values, List<UserConfigKvDef> writableConfigs, List<UserConfigMO> configList,
                               List<UpsertUserConfigLO> configLOs) {
        if (CollectionUtils.isEmpty(values)) {
            return;
        }

        for (Map.Entry<String, String> entry : values.entrySet()) {
            UserConfigKvDef definition = writableConfigs.stream().filter(c -> c.getConfigName().equals(entry.getKey())).findFirst().orElse(null);
            if (definition != null) {
                upsertOneConfig(ownerUid, definition, entry.getValue(), configList, configLOs);
            }
        }
    }

    private void upsertOneConfig(String ownerUid, UserConfigKvDef defaultConfig, String configValue, List<UserConfigMO> configList, List<UpsertUserConfigLO> configLOs) {
        DmSysUserConfDO oldConfig = systemDal.userConfMapper().queryByUidAndConfigName(ownerUid, defaultConfig.getConfigName());
        String newValue = configValue;
        if (newValue != null) {
            newValue = newValue.trim();
        }

        DdlOption option = ONLINE_DDL_OPTIONS.get(defaultConfig.getConfigName());
        if (option != null) {
            newValue = Integer.toString(option.parse(defaultConfig.getConfigName(), newValue));
        }

        if (defaultConfig.isSecret() && StringUtils.isNotBlank(newValue)) {
            newValue = CryptService.INSTANCE.encryptUseDefaultKeyAndSalt(newValue);
        }

        if (oldConfig == null) {
            insertConfig(ownerUid, defaultConfig, newValue, configList, configLOs);
        } else {
            updateConfig(ownerUid, oldConfig, defaultConfig, newValue, configList, configLOs);
        }
    }

    private void updateConfig(String ownerUid, DmSysUserConfDO oldConfig, UserConfigKvDef defaultConfig, String newValue, List<UserConfigMO> configList,
                              List<UpsertUserConfigLO> configLOs) {
        String configName = defaultConfig.getConfigName();

        UpsertUserConfigLO configLO = new UpsertUserConfigLO();
        configLO.setConfigName(configName);
        configLO.setNeedCreate(false);
        if (!defaultConfig.isSecret()) {
            configLO.setOldConfigValue(oldConfig.getConfigValue());
            configLO.setConfigValue(newValue);
        }
        configLOs.add(configLO);

        UserConfigMO configMO = new UserConfigMO();
        configMO.setConfig(configName);
        configMO.setOldValue(oldConfig.getConfigValue());
        configMO.setNewValue(newValue);
        configMO.setDefaultValue(defaultConfig.getDefaultValue());
        configMO.setTagType(defaultConfig.getUserConfigTagType());
        configMO.setInsert(false);
        configMO.setUpdate(true);
        configMO.setDelete(false);
        configList.add(configMO);

        systemDal.userConfMapper().updateUserConfig(ownerUid, configName, newValue);
    }

    private void insertConfig(String ownerUid, UserConfigKvDef defaultConfig, String newValue, List<UserConfigMO> configList, List<UpsertUserConfigLO> configLOs) {
        String configName = defaultConfig.getConfigName();
        UpsertUserConfigLO configLO = new UpsertUserConfigLO();
        configLO.setConfigName(configName);
        configLO.setNeedCreate(true);
        if (!defaultConfig.isSecret()) {
            configLO.setConfigValue(newValue);
        }
        configLOs.add(configLO);

        UserConfigMO configMO = new UserConfigMO();
        configMO.setConfig(configName);
        configMO.setOldValue(null);
        configMO.setNewValue(newValue);
        configMO.setDefaultValue(defaultConfig.getDefaultValue());
        configMO.setTagType(defaultConfig.getUserConfigTagType());
        configMO.setInsert(true);
        configMO.setUpdate(false);
        configMO.setDelete(false);
        configList.add(configMO);

        DmSysUserConfDO newConfig = new DmSysUserConfDO();
        newConfig.setUid(ownerUid);
        newConfig.setConfigName(configName);
        newConfig.setConfigValue(newValue);
        systemDal.userConfMapper().insert(newConfig);
    }

    public List<UserConfigKvDef> fetchUserDefinedDefaultConfig(String uid) {
        return buildDefaultConfigs(uid, this.authDal.userMapper().queryByUid(uid));
    }

    private List<UserConfigKvDef> buildDefaultConfigs(String uid, DmAuthUserDO owner) {
        if (isPrimary(owner)) {
            return collectConfigs(new RootUserConfig(), uid);
        } else {
            return collectConfigs(new NormalUserConfig(), uid);
        }
    }

    private static boolean isPrimary(DmAuthUserDO owner) {
        return owner != null && (owner.getParentId() == null || owner.getParentId() <= 0);
    }

    @Override
    public List<DmSysUserConfDO> getSpecifiedConfigs(String uid, List<String> configNames) {
        List<DmSysUserConfDO> configs = systemDal.userConfMapper().listByUidAndConfigNames(uid, configNames);
        if (configs != null) {
            Map<String, DmSysUserConfDO> configMap = configsByName(configs);

            List<DmSysUserConfDO> normalizedConfigs = new ArrayList<>();
            for (String configName : configNames) {
                DmSysUserConfDO configDO = configMap.get(configName);
                if (configDO == null) {
                    continue;
                }
                configDO.setConfigName(configName);
                normalizedConfigs.add(configDO);
            }
            return normalizedConfigs;
        }

        return Collections.emptyList();
    }

    @Override
    public DmSysUserConfDO getSpecifiedConfig(String uid, String configName) {
        return systemDal.userConfMapper().queryByUidAndConfigName(uid, configName);
    }

    @Override
    public int languageMaxRequests() {
        return Math.max(1, this.systemDal.fetchSystemConf(RootUserConfig.Fields.languageMaxRequests, Integer.class, DEFAULT_LANGUAGE_MAX_REQUESTS));
    }

    @Override
    public int languageMaxRequests(String uid) {
        int systemLimit = languageMaxRequests();
        if (StringUtils.isBlank(uid)) {
            return systemLimit;
        }

        Integer value = this.systemDal.fetchUserConf(uid, RootUserConfig.Fields.languageMaxRequestsByUser, Integer.class, DEFAULT_LANGUAGE_MAX_REQUESTS_BY_USER);
        int userLimit = Math.max(1, value);
        return Math.min(systemLimit, userLimit);
    }

    @Override
    public int languageMaxRequestKiloByte() {
        int maxKiloByte = this.systemDal.fetchSystemConf(RootUserConfig.Fields.languageMaxRequestKiloByte, Integer.class, DEFAULT_LANGUAGE_MAX_REQUEST_KB);
        return Math.max(64, Math.min(16384, maxKiloByte));
    }

    @Override
    public String defaultLanguage() {
        String language = this.systemDal.fetchSystemConf(RootUserConfig.Fields.defaultLanguage, String.class, DEFAULT_LANGUAGE);
        return StringUtils.defaultIfBlank(language, DEFAULT_LANGUAGE);
    }

    @Override
    public int sqlFileMaxSize() {
        int maxSize = this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalSqlFileMaxMegaByte, Integer.class, DEFAULT_SQL_FILE_MAX_SIZE);
        return Math.max(1, Math.min(DEFAULT_SQL_FILE_MAX_SIZE, maxSize));
    }

    @Override
    public int approvalExplainMaxSize() {
        return this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalDmlExplainMaxStatements, Integer.class, DEFAULT_DML_EXPLAIN_MAX_STATEMENTS);
    }

    @Override
    public boolean approvalAiAnalysisEnabled() {
        Boolean enabled = this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalAiAnalysisEnabled, Boolean.class, Boolean.FALSE);
        return Boolean.TRUE.equals(enabled);
    }

    private void validateConfig(UpsertUserConfigFO config) {
        Map<String, String> merged = new HashMap<>();
        if (CollectionUtils.isNotEmpty(config.getUpdateConfigs())) {
            merged.putAll(config.getUpdateConfigs());
        }

        if (CollectionUtils.isNotEmpty(config.getNeedCreateConfigs())) {
            merged.putAll(config.getNeedCreateConfigs());
        }

        try {
            ExportSettings.from(merged);
        } catch (IllegalArgumentException e) {
            throw new ErrorMessageException(DmI18nUtils.getMessage(I18nDmMsgKeys.EXPORT_SETTINGS_INVALID));
        }

        if (!merged.containsKey(RootUserConfig.Fields.approvalAiAnalysisEnabled) && !merged.containsKey(RootUserConfig.Fields.approvalAiAnalysisEngineId)) {
            return;
        }

        String enabledKey = RootUserConfig.Fields.approvalAiAnalysisEnabled;
        String engineKey = RootUserConfig.Fields.approvalAiAnalysisEngineId;
        boolean effectiveEnabled = merged.containsKey(enabledKey) ? Boolean.parseBoolean(merged.get(enabledKey)) : this.approvalAiAnalysisEnabled();
        String effectiveEngineId = merged.containsKey(engineKey) ? merged.get(engineKey) : this.approvalAiAnalysisEngineId();
        if (effectiveEnabled && StringUtils.isBlank(effectiveEngineId)) {
            throw new ErrorMessageException("AI engine model is required when AI Approval Analysis is enabled");
        }
    }

    @Override
    public String approvalAiAnalysisEngineId() {
        String engineId = this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalAiAnalysisEngineId, String.class, "");
        return StringUtils.isBlank(engineId) ? "" : engineId.trim();
    }

    @Override
    public int approvalAiAnalysisTimeoutSec() {
        int timeoutSec = this.systemDal.fetchSystemConf(RootUserConfig.Fields.approvalAiAnalysisTimeoutSec, Integer.class, DEFAULT_AI_ANALYSIS_TIMEOUT_SEC);
        return Math.max(15, Math.min(300, timeoutSec));
    }

    @Override
    public void initSubAccountConfigs(String uid) {
        NormalUserConfig config = new NormalUserConfig();
        List<UserConfigKvDef> defs = collectConfigs(config, uid);
        insertConfigDefs(defs);
    }

    private List<UserConfigKvDef> collectConfigs(Object instance, String uid) {
        List<UserConfigKvDef> configs = new ArrayList<>();
        collectConfigs(instance, uid, instance.getClass(), configs);
        return configs;
    }

    private void collectConfigs(Object instance, String uid, Class<?> clazz, List<UserConfigKvDef> configs) {
        try {
            Field[] fields = clazz.getDeclaredFields();

            for (Field field : fields) {
                field.setAccessible(true);

                UserConfigDef configDef = field.getAnnotation(UserConfigDef.class);
                if (configDef == null) {
                    continue;
                }

                String val = configDef.defaultValue();
                Object oriVal = field.get(instance);
                if (oriVal != null) {
                    val = String.valueOf(oriVal);
                }

                configs.add(genConfigDef(configDef, val, uid));
            }

            if (clazz.getSuperclass() != null && clazz.getSuperclass() != Object.class) {
                collectConfigs(instance, uid, clazz.getSuperclass(), configs);
            }
        } catch (Exception e) {
            String msg = "collect field value failed,msg:" + ExceptionUtils.getRootCauseMessage(e);
            log.error(msg, e);
            throw new RuntimeException(msg, e);
        }
    }

    private UserConfigKvDef genConfigDef(UserConfigDef configDef, String val, String uid) {
        UserConfigKvDef config = new UserConfigKvDef();
        config.setConfigName(configDef.name());
        config.setConfigValue(val);
        config.setUid(uid);
        config.setValueRange(configDef.valueRange());
        config.setUserConfigTagType(configDef.configTagType());
        config.setConfBelong(configDef.confBelong());
        config.setConfValType(configDef.kvConfWebOp());

        config.setDefaultValue(configDef.defaultValue());
        config.setReadOnly(configDef.readOnly());
        config.setSecret(configDef.isSecret());
        config.setDescKey(configDef.descKey().name());

        return config;
    }

    protected void insertConfigDefs(List<UserConfigKvDef> defs) {
        for (UserConfigKvDef obj : defs) {
            DmSysUserConfDO configDO = new DmSysUserConfDO();
            configDO.setUid(obj.getUid());
            configDO.setConfigName(obj.getConfigName());
            configDO.setConfigValue(obj.getConfigValue());
            if (obj.isSecret() && StringUtils.isNotBlank(obj.getConfigValue())) {
                String val = CryptService.INSTANCE.encryptUseDefaultKeyAndSalt(obj.getConfigValue());
                configDO.setConfigValue(val);
            }

            systemDal.userConfMapper().insert(configDO);
        }
    }

    protected List<RdpUserConfigVO> convertToVO(List<DmSysUserConfDO> configs) {
        List<RdpUserConfigVO> userConfigs = new ArrayList<>();
        for (DmSysUserConfDO config : configs) {
            userConfigs.add(RdpConvertUtils.convertToUserConfigVO(config));
        }

        return userConfigs;
    }
}
