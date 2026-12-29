<template>
  <div class="page-shell preference-page">
    <div class="page-shell__body">
      <AppPageTabs :model-value="activeTab" :tabs="tabs" @change="handleTabChange" />

      <div class="page-panel-body preference-panel">
        <Spin v-if="activeState.loading" fix />

        <Alert v-if="!canEdit" type="info" show-icon class="preference-readonly-alert">
          {{ $t('preference-readonly-help') }}
        </Alert>

        <Form
          v-if="activeState.loaded"
          ref="preferenceForm"
          :key="`${activeTab}-${activeState.revision}`"
          :model="activeState.draftValues"
          :rules="formRules"
          label-position="top"
          class="preference-form"
        >
          <section v-for="section in activeSections" :key="section.name" class="page-section preference-section">
            <div class="page-section__title">{{ $t(section.titleKey) }}</div>
            <p v-if="section.pluginStatusField" class="preference-section-status" role="status">
              {{ $t(getPluginStatusKey(activeState.configMeta[section.pluginStatusField])) }}
            </p>

            <div class="preference-fields">
              <FormItem
                v-for="field in section.fields"
                :key="field.key"
                :label="field.tooltipKey ? undefined : $t(field.labelKey)"
                :label-for="field.widget === 'switch' ? undefined : field.key"
                :prop="field.key"
              >
                <template v-if="field.tooltipKey" #label>
                  <span class="preference-field-label-with-tip">
                    <span>{{ $t(field.labelKey) }}</span>
                    <Poptip trigger="hover" transfer popper-class="description-popup" :content="$t(field.tooltipKey)">
                      <Icon type="ios-help-circle-outline" :size="15" class="preference-field-tip-icon" role="img" :aria-label="$t('shuo-ming')" />
                    </Poptip>
                  </span>
                </template>
                <PreferenceSettingField
                  :field="field"
                  :options="resolveFieldOptions(field)"
                  :model-value="activeState.draftValues[field.key]"
                  :disabled="activeState.saving || isFieldDisabled(field)"
                  :secret-configured="activeState.configMeta[field.key]?.secretConfigured"
                  @update:model-value="setDraftValue(field.key, $event)"
                />
                <p v-if="field.helpKey" class="preference-field-help">{{ $t(field.helpKey) }}</p>
              </FormItem>

              <template v-if="section.name === 'kafka' && showKafkaTrustStore">
                <FormItem :label="$t('preference-kafka-trust-store-file')">
                  <div class="preference-trust-store-actions">
                    <span role="status">{{ $t(kafkaTrustStoreStatusKey) }}</span>
                    <Upload
                      action="#"
                      accept=".p12,.pfx"
                      :show-upload-list="false"
                      :before-upload="selectKafkaTrustStore"
                      :disabled="kafkaTrustStoreDisabled"
                    >
                      <Button :disabled="kafkaTrustStoreDisabled">
                        {{ $t(kafkaTrustStoreConfigured ? 'preference-kafka-trust-store-replace' : 'xuan-ze-wen-jian') }}
                      </Button>
                    </Upload>
                    <Button v-if="kafkaTrustStoreFile" type="text" :disabled="kafkaTrustStoreDisabled" @click="clearKafkaTrustStoreDraft">
                      {{ $t('preference-kafka-trust-store-cancel-selection') }}
                    </Button>
                    <Button
                      v-else-if="kafkaTrustStoreConfigured"
                      type="text"
                      :disabled="kafkaTrustStoreDisabled"
                      @click="kafkaTrustStoreRemoved = !kafkaTrustStoreRemoved"
                    >
                      {{ $t(kafkaTrustStoreRemoved ? 'preference-kafka-trust-store-undo-removal' : 'preference-kafka-trust-store-remove') }}
                    </Button>
                  </div>
                  <p class="preference-field-help">{{ $t('preference-kafka-trust-store-file-help') }}</p>
                </FormItem>
                <FormItem :label="$t('preference-kafka-trust-store-password')" label-for="sqlAuditKafkaTrustStorePassword">
                  <Input
                    id="sqlAuditKafkaTrustStorePassword"
                    v-model="kafkaTrustStorePassword"
                    type="password"
                    autocomplete="new-password"
                    aria-describedby="sqlAuditKafkaTrustStorePasswordHint"
                    :disabled="kafkaTrustStoreDisabled || !kafkaTrustStoreFile"
                  />
                  <p id="sqlAuditKafkaTrustStorePasswordHint" class="preference-field-help">{{ $t('preference-kafka-trust-store-password-help') }}</p>
                </FormItem>
              </template>
            </div>
          </section>
        </Form>

        <div v-else-if="!activeState.loading" class="preference-load-empty">
          {{ $t('preference-load-failed') }}
        </div>
      </div>
    </div>

    <div v-if="canEdit" class="page-shell__footer preference-footer">
      <Button :disabled="!activeDirty || activeState.loading || activeState.saving" @click="resetActiveDraft">
        {{ $t('qu-xiao') }}
      </Button>
      <Button type="primary" :loading="activeState.saving" :disabled="!activeDirty || activeState.loading" @click="saveActiveTab">
        {{ $t('bao-cun') }}
      </Button>
    </div>
  </div>
</template>

<script>
import { mapState } from 'vuex';
import AppPageTabs from '@/components/layout/AppPageTabs';
import PreferenceSettingField from '@/views/system/PreferenceSettingField';
import { getPreferenceTab, getPreferenceTabFields, PREFERENCE_TABS } from '@/views/system/preferenceConfig';

const SQL_AUDIT_TAB = 'sql-audit';
const KAFKA_TLS_PROTOCOLS = ['SSL', 'SASL_SSL'];
const KAFKA_TRUST_STORE_MODE_KEY = 'sqlAuditKafkaTrustStoreMode';
const KAFKA_TRUST_CERTIFICATES_KEY = 'sqlAuditKafkaTrustCertificatesPem';

function createTabStates() {
  const states = {};
  PREFERENCE_TABS.forEach((tab) => {
    states[tab.name] = {
      loaded: false,
      loading: false,
      saving: false,
      revision: 0,
      configMeta: {},
      originalValues: {},
      draftValues: {}
    };
  });
  return states;
}

function normalizeTabName(tabName) {
  if (PREFERENCE_TABS.some((tab) => !tab.hidden && tab.name === tabName)) {
    return tabName;
  }
  return PREFERENCE_TABS.find((tab) => !tab.hidden).name;
}

export default {
  name: 'Preference',
  components: {
    AppPageTabs,
    PreferenceSettingField
  },
  data() {
    return {
      activeTab: normalizeTabName(this.$route.query.tab),
      tabStates: createTabStates(),
      aiEngineOptions: [],
      kafkaTrustStoreFile: null,
      kafkaTrustStorePassword: '',
      kafkaTrustStoreRemoved: false
    };
  },
  computed: {
    ...mapState(['myAuth', 'globalSetting']),
    tabs() {
      return PREFERENCE_TABS.filter((tab) => !tab.hidden).map((tab) => ({
        name: tab.name,
        label: this.$t(tab.labelKey),
        disabled: this.activeState.saving && tab.name !== this.activeTab
      }));
    },
    activeSections() {
      return getPreferenceTab(this.activeTab).sections.filter(
        (section) => !section.requiredFeature || this.globalSetting?.features?.[section.requiredFeature]
      );
    },
    activeFields() {
      return this.activeSections.flatMap((section) => section.fields);
    },
    activeState() {
      return this.tabStates[this.activeTab];
    },
    activeDirty() {
      const trustStoreChanged = this.showKafkaTrustStore && (this.kafkaTrustStoreFile || this.kafkaTrustStoreRemoved);
      return this.getDirtyKeys(this.activeTab).length > 0 || Boolean(trustStoreChanged);
    },
    canEdit() {
      return this.myAuth.includes('RDP_PRI_USER_KV_CONF_W');
    },
    showKafkaTrustStore() {
      return this.activeTab === SQL_AUDIT_TAB && KAFKA_TLS_PROTOCOLS.includes(this.activeState.draftValues.sqlAuditKafkaSecurityProtocol);
    },
    kafkaTrustStoreConfigured() {
      return this.activeState.configMeta[KAFKA_TRUST_CERTIFICATES_KEY]?.secretConfigured === true;
    },
    kafkaTrustStoreStatusKey() {
      if (this.kafkaTrustStoreFile) {
        return 'preference-kafka-trust-store-file-selected';
      }
      if (this.kafkaTrustStoreRemoved) {
        return 'preference-kafka-trust-store-pending-removal';
      }
      return this.kafkaTrustStoreConfigured ? 'zheng-shu-yi-pei-zhi' : 'zheng-shu-wei-pei-zhi';
    },
    kafkaTrustStoreDisabled() {
      return !this.canEdit || this.activeState.saving || this.activeState.configMeta.sqlAuditKafkaEnabled?.pluginAvailable !== true;
    },
    formRules() {
      const rules = {};
      this.activeFields.forEach((field) => {
        if (field.widget === 'number') {
          rules[field.key] = [
            {
              trigger: field.deferRangeValidation ? 'blur' : 'change',
              validator: (rule, value, callback) => {
                if (typeof value !== 'number' || !Number.isInteger(value)) {
                  callback(new Error(this.$t('preference-validation-integer')));
                  return;
                }
                if (value < field.min || value > field.max) {
                  callback(new Error(this.$t('preference-validation-range', [field.min, field.max])));
                  return;
                }
                callback();
              }
            }
          ];
          return;
        }

        if (field.required) {
          rules[field.key] = [
            {
              trigger: 'change',
              validator: (rule, value, callback) => {
                if (field.dependsOnToggle && !this.activeState.draftValues[field.dependsOnToggle]) {
                  callback();
                  return;
                }
                if (value === undefined || value === null || String(value).trim() === '') {
                  callback(new Error(this.$t(field.requiredMessageKey || 'preference-validation-required')));
                  return;
                }
                callback();
              }
            }
          ];
        }
      });
      return rules;
    }
  },
  mounted() {
    window.addEventListener('beforeunload', this.handleBeforeUnload);
    this.loadTab(this.activeTab).finally(() => {
      this.syncTabQuery();
    });
  },
  beforeUnmount() {
    window.removeEventListener('beforeunload', this.handleBeforeUnload);
  },
  beforeRouteUpdate(to, from, next) {
    const nextTab = this.normalizeTabName(to.query.tab);
    if (nextTab === this.activeTab) {
      next();
      return;
    }

    this.confirmDiscardIfNeeded().then((confirmed) => {
      if (!confirmed) {
        next(false);
        return;
      }
      this.resetTabDraft(this.activeTab);
      this.activeTab = nextTab;
      next();
      this.loadTab(nextTab);
    });
  },
  beforeRouteLeave(to, from, next) {
    this.confirmDiscardIfNeeded().then((confirmed) => {
      next(confirmed);
    });
  },
  methods: {
    normalizeTabName(tabName) {
      return normalizeTabName(tabName);
    },
    syncTabQuery() {
      if (this.$route.query.tab === this.activeTab) {
        return;
      }
      this.$router.replace({
        path: this.$route.path,
        query: {
          ...this.$route.query,
          tab: this.activeTab
        }
      });
    },
    handleTabChange(tabName) {
      const nextTab = this.normalizeTabName(tabName);
      if (nextTab === this.activeTab) {
        return;
      }

      this.confirmDiscardIfNeeded().then((confirmed) => {
        if (!confirmed) {
          return;
        }
        this.resetTabDraft(this.activeTab);
        this.activeTab = nextTab;
        this.syncTabQuery();
        this.loadTab(nextTab);
      });
    },
    confirmDiscardIfNeeded() {
      if (!this.activeDirty) {
        return Promise.resolve(true);
      }

      return new Promise((resolve) => {
        this.$Modal.confirm({
          title: this.$t('preference-unsaved-title'),
          content: this.$t('preference-unsaved-content'),
          okText: this.$t('preference-discard-and-continue'),
          cancelText: this.$t('qu-xiao'),
          onOk: () => resolve(true),
          onCancel: () => resolve(false)
        });
      });
    },
    handleBeforeUnload(event) {
      if (!this.activeDirty) {
        return;
      }
      event.preventDefault();
      event.returnValue = '';
    },
    getDirtyKeys(tabName) {
      const state = this.tabStates[tabName];
      if (!state.loaded) {
        return [];
      }
      return getPreferenceTabFields(tabName)
        .filter(
          (field) =>
            !this.isFieldDisabled(field, state) &&
            this.serializeFieldValue(field, state.draftValues[field.key]) !== this.serializeFieldValue(field, state.originalValues[field.key])
        )
        .map((field) => field.key);
    },
    parseConfigValue(field, config) {
      if (field.widget === 'password') {
        return '';
      }

      let value = config?.configValue;
      if (value === undefined || value === null) {
        value = field.defaultValue;
      }

      if (field.widget === 'switch') {
        if (typeof value === 'boolean') {
          return value;
        }
        return String(value).toLowerCase() === 'true';
      }
      if (field.widget === 'number') {
        if (value === '') {
          return null;
        }
        const numberValue = Number(value);
        if (!Number.isInteger(numberValue)) {
          return null;
        }
        return numberValue;
      }
      return value ?? '';
    },
    serializeFieldValue(field, value) {
      if (field.widget === 'switch') {
        return String(Boolean(value));
      }
      if (field.widget === 'number') {
        if (value === undefined || value === null || value === '') {
          return '';
        }
        return String(value);
      }
      return String(value ?? '').trim();
    },
    async loadTab(tabName, force = false) {
      const state = this.tabStates[tabName];
      if ((state.loaded && !force) || state.loading) {
        return;
      }

      state.loading = true;
      const fields = getPreferenceTabFields(tabName);
      const configNames = fields.map((field) => field.key);
      if (tabName === SQL_AUDIT_TAB) {
        configNames.push(KAFKA_TRUST_CERTIFICATES_KEY);
      }
      try {
        const res = await this.$services.rdpUserConfigGetUserSpecifiedConfs({
          data: { configNames }
        });
        if (!res.success) {
          return;
        }

        const configMap = res.data || {};
        const configMeta = {};
        const values = {};
        fields.forEach((field) => {
          const config = configMap[field.key];
          configMeta[field.key] = config || {
            configName: field.key,
            needCreated: true,
            readOnly: false
          };
          values[field.key] = this.parseConfigValue(field, config);
        });
        if (tabName === SQL_AUDIT_TAB) {
          configMeta[KAFKA_TRUST_CERTIFICATES_KEY] = {
            secretConfigured: configMap[KAFKA_TRUST_CERTIFICATES_KEY]?.secretConfigured === true
          };
        }

        state.configMeta = configMeta;
        state.originalValues = { ...values };
        state.draftValues = { ...values };
        if (tabName === 'approval') {
          await this.loadAiEngineOptions();
        }
        state.loaded = true;
        state.revision += 1;
        await this.$nextTick();
        state.originalValues = { ...state.draftValues };
      } finally {
        state.loading = false;
      }
    },
    async loadAiEngineOptions() {
      try {
        const res = await this.$services.dmAiEngineListOptions({ data: {} });
        if (res?.success && Array.isArray(res.data)) {
          this.aiEngineOptions = res.data.map((item) => ({
            value: item.id,
            label: item.model ? `${item.name} (${item.model})` : item.name
          }));
          return;
        }
      } catch (e) {
        // Keep empty list when user has no AI engine read access or request fails.
      }
      this.aiEngineOptions = [];
    },
    resolveFieldOptions(field) {
      if (field.optionsSource === 'aiEngines') {
        return this.aiEngineOptions;
      }
      return field.options || null;
    },
    setDraftValue(configKey, value) {
      this.activeState.draftValues[configKey] = value === undefined ? '' : value;
      if (configKey === 'approvalAiAnalysisEnabled' && !value) {
        this.$nextTick(() => {
          this.$refs.preferenceForm?.clearValidate?.();
        });
      }
      if (configKey === 'sqlAuditKafkaSecurityProtocol' && !this.showKafkaTrustStore) {
        this.clearKafkaTrustStoreDraft();
      }
    },
    isFieldDisabled(field, state = this.activeState) {
      const config = state.configMeta[field.key];
      return (
        !this.canEdit ||
        Boolean(config?.readOnly) ||
        (field.requiresPlugin === true && config?.pluginAvailable !== true) ||
        Boolean(field.dependsOnToggle && !state.draftValues[field.dependsOnToggle])
      );
    },
    selectKafkaTrustStore(file) {
      if (this.showKafkaTrustStore && !this.kafkaTrustStoreDisabled) {
        this.clearKafkaTrustStoreDraft();
        this.kafkaTrustStoreFile = file;
      }
      return false;
    },
    clearKafkaTrustStoreDraft() {
      this.kafkaTrustStoreFile = null;
      this.kafkaTrustStorePassword = '';
      this.kafkaTrustStoreRemoved = false;
    },
    getPluginStatusKey(config) {
      if (config?.pluginAvailable === false) {
        return 'preference-plugin-unavailable';
      }
      if (config?.effectiveEnabled === true) {
        return 'preference-plugin-effective';
      }
      return 'preference-plugin-ineffective';
    },
    resetTabDraft(tabName) {
      const state = this.tabStates[tabName];
      state.draftValues = { ...state.originalValues };
      state.revision += 1;
      if (tabName === SQL_AUDIT_TAB) {
        this.clearKafkaTrustStoreDraft();
      }
    },
    resetActiveDraft() {
      this.resetTabDraft(this.activeTab);
      this.$nextTick(() => {
        this.$refs.preferenceForm?.clearValidate?.();
      });
    },
    saveTabConfig(config) {
      if (this.activeTab !== SQL_AUDIT_TAB) {
        return this.$services.rdpUserConfigUpsertUserConfigs({ data: config });
      }

      const data = new FormData();
      if (this.showKafkaTrustStore && this.kafkaTrustStoreFile) {
        config.updateConfigs[KAFKA_TRUST_STORE_MODE_KEY] = 'PKCS12';
        data.append('trustStoreFile', this.kafkaTrustStoreFile);
        data.append('trustStorePassword', this.kafkaTrustStorePassword);
      } else if (this.showKafkaTrustStore && this.kafkaTrustStoreRemoved) {
        config.updateConfigs[KAFKA_TRUST_STORE_MODE_KEY] = 'JVM_DEFAULT';
      }
      data.append('config', new Blob([JSON.stringify(config)], { type: 'application/json' }));
      return this.$services.rdpUserConfigUpsertSqlAuditExportConfig({ data, headers: { 'Content-Type': 'multipart/form-data' } });
    },
    async saveActiveTab() {
      const tabName = this.activeTab;
      const state = this.activeState;
      if (!this.canEdit || !this.activeDirty || state.loading || state.saving) {
        return;
      }

      state.saving = true;
      try {
        const valid = await this.$refs.preferenceForm.validate();
        if (!valid || tabName !== this.activeTab) {
          return;
        }

        const updateConfigs = {};
        const needCreateConfigs = {};
        const dirtyKeys = new Set(this.getDirtyKeys(tabName));
        this.activeFields.forEach((field) => {
          if (!dirtyKeys.has(field.key)) {
            return;
          }

          const value = this.serializeFieldValue(field, state.draftValues[field.key]);
          const config = state.configMeta[field.key];
          if (config?.needCreated) {
            needCreateConfigs[field.key] = value;
          } else {
            updateConfigs[field.key] = value;
          }
        });

        const res = await this.saveTabConfig({ updateConfigs, needCreateConfigs });
        if (!res.success) {
          return;
        }
        if (tabName === SQL_AUDIT_TAB) {
          this.clearKafkaTrustStoreDraft();
        }
        this.$Message.success(this.$t('preference-save-success'));
        await this.loadTab(tabName, true);
        await this.$store.dispatch('getDmGlobalConfig');
      } finally {
        state.saving = false;
      }
    }
  }
};
</script>

<style lang="less" scoped>
.page-shell {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  height: 100%;
}

.page-shell__body {
  position: relative;
  display: flex;
  flex: 1;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.page-panel-body {
  padding: 16px 24px;
}

.preference-panel {
  position: relative;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}

.preference-readonly-alert {
  margin-bottom: 24px;
}

.preference-form {
  display: flex;
  flex-direction: column;
  gap: 32px;
  max-width: 1040px;
}

.preference-section {
  margin: 0;
}

.page-section__title {
  position: relative;
  margin-bottom: 16px;
  padding-left: 11px;
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 500;
  line-height: 1.5;
}

.page-section__title::before {
  position: absolute;
  top: 5px;
  bottom: 5px;
  left: 0;
  width: 3px;
  border-radius: 2px;
  background: var(--primary-color);
  content: '';
}

.preference-section-status {
  margin: 0 0 16px 11px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.5;
}

.preference-fields {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px 32px;
  padding-left: 11px;
}

.preference-form :deep(.ivu-form-item) {
  min-width: 0;
  margin-bottom: 16px;
}

.preference-form :deep(.ivu-form-item-label) {
  padding-bottom: 8px;
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 500;
}

.preference-field-help {
  margin-top: 7px;
  color: var(--text-tertiary);
  font-size: 12px;
  line-height: 1.5;
}

.preference-field-label-with-tip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.preference-field-tip-icon {
  color: var(--text-tertiary);
  cursor: help;
}

.preference-trust-store-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  color: var(--text-secondary);
}

.preference-load-empty {
  padding: 48px 0;
  color: var(--text-tertiary);
  text-align: center;
}

.page-shell__footer {
  display: flex;
  flex: 0 0 auto;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 64px;
  padding: 12px 24px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-card);
}

@media (max-width: 767px) {
  .page-panel-body {
    padding: 16px;
  }

  .preference-fields {
    grid-template-columns: minmax(0, 1fr);
    gap: 4px;
  }

  .page-shell__footer {
    flex-wrap: wrap;
    padding: 12px 16px;
  }
}
</style>
