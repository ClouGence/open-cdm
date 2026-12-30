<template>
  <div class="ticket-create-container">
    <Spin v-if="prefillLoading" fix />
    <Alert v-if="$route.query.sourceTicketId && !prefillLoading && prefillError" type="error" show-icon class="similar-ticket-notice">
      {{ $t('ticket-similar-load-failed') }}
      <Button type="text" @click="loadSimilarTicket">{{ $t('zhong-shi') }}</Button>
    </Alert>
    <div class="create-content-container" :inert="prefillLoading || prefillError">
      <div class="create-ticket-editor">
        <div class="create-ticket-editor-toolbar">
          <div class="page-section__title">{{ $t('mu-biao') }}</div>
          <DsSelect
            :ticketData="ticketData"
            :handleChangeInstance="handleChangeInstance"
            :allDsList="allDsList"
            :allEnvList="allEnvList"
            :handle-catalog-change="handleCatalogChange"
            :selectedDs="selectedDs"
            required
            :error="instanceRequiredError"
            @restore-schema="restoreSchema"
            @restore-catalog="restoreCatalog"
            :show-table="!!tablePickerLevels"
            :tables="importTables"
            :tables-loading="tablesLoading"
            @refresh-tables="loadImportTables(true)"
          />
        </div>
        <ImportPanel
          v-if="ticketData.purpose === 'IMPORT'"
          :key="prefillRouteKey"
          :target-table="ticketData.importTable || ''"
          :data-source-type="ticketData.dataSourceType"
          @show-target="showImportTable = $event"
          :target-ready="importTargetReady"
          :limit="sqlFileMaxMegaByte"
          @ready="importReady = $event"
        />
        <div v-show="ticketData.purpose !== 'IMPORT'" class="editor">
          <div class="ticket-sql-heading">
            <div class="page-section__title">
              {{ $t('sql-gong-dan') }}
              <Poptip v-if="isExport" trigger="hover" transfer popper-class="description-popup" :content="$t('ticket-export-hint')">
                <Icon class="ticket-export-hint" type="ios-help-circle-outline" :size="16" role="img" :aria-label="$t('shuo-ming')" />
              </Poptip>
            </div>
            <div v-if="isExport" class="ticket-export-format">
              <label for="ticket-export-format">{{ $t('dao-chu-ge-shi') }}</label>
              <a-select id="ticket-export-format" v-model:value="ticketData.exportFormat">
                <a-select-option v-for="format in ['CSV', 'SQL', 'JSON', 'XLSX']" :key="format" :value="format">
                  {{ $t('ticket-export-format.' + format) }}
                </a-select-option>
              </a-select>
            </div>
          </div>
          <div class="sql-editor-content">
            <ticket-editor ref="rawSqlEditor" :data-source-type="ticketData.dataSourceType" />
          </div>
        </div>
      </div>
      <div class="create-ticket-content">
        <a-form label-position="top" :labelCol="{ span: 24 }" :label-wrap="true" :model="ticketData" :rules="ticketRuleValidate" ref="ticketContent">
          <a-form-item :label="$t('ticket-purpose')" name="purpose">
            <RadioGroup v-model="ticketData.purpose" vertical class="ticket-purpose-radio-group" @on-change="handleCloseValidationResult">
              <Radio :label="'EXECUTE'">{{ $t('ticket-purpose-execute') }}</Radio>
              <Radio :label="'IMPORT'">{{ $t('imp-title') }}</Radio>
              <Radio :label="'EXPORT'">{{ $t('shu-ju-dao-chu') }}</Radio>
            </RadioGroup>
          </a-form-item>
          <a-form-item :label="$t('biao-ti')" name="ticketTitle">
            <Input v-model="ticketData.ticketTitle" />
          </a-form-item>
          <a-form-item :label="$t('xu-qiu-miao-shu')" name="description">
            <Input type="textarea" v-model="ticketData.description" :rows="4" />
          </a-form-item>
        </a-form>
        <div class="create-ticket-form-btn">
          <Button
            type="primary"
            :loading="loading"
            :disabled="loading || prefillLoading || prefillError || !ticketData.ticketEnable || (ticketData.purpose === 'IMPORT' && !importReady)"
            @click="handleSubmitTicket(false)"
          >
            {{ $t('jiao-yan-0') }}
          </Button>
          <Button type="primary" ghost v-if="showForceBtn" :loading="loading" :disabled="loading" @click="handleSubmitTicket(true)">
            {{ $t('qiang-zhi-ti-jiao') }}
          </Button>
        </div>
      </div>
    </div>
    <CCModal
      v-model="showValidationResultModal"
      :width="800"
      :title="$t('gui-ze-xiao-yan-shi-bai')"
      wrap-class-name="ticket-rule-validation-modal"
      @on-cancel="handleCloseValidationResult"
    >
      <div v-if="canFilterValidationResults" class="validation-result-toolbar">
        <Checkbox v-model="showCheckedOnlyError">{{ $t('jin-xian-shi-yan-zhong') }}</Checkbox>
      </div>
      <Table :columns="validationResultColumns" :data="filteredValidationResults" border stripe max-height="360">
        <template #lines="{ row }">
          <Tooltip :content="formatRuleLocations(row)" placement="top" transfer>
            <div class="lines-cell">
              {{ formatRuleLocations(row) }}
            </div>
          </Tooltip>
        </template>
        <template #warnLevel="{ row }">
          <Tag :color="row.ruleLevel === 'SUGGEST' ? 'warning' : 'error'">
            {{ RULE_WARN_LEVEL[row.ruleLevel] }}
          </Tag>
        </template>
      </Table>
      <template #footer>
        <Button v-if="showForceBtn" type="primary" :loading="loading" :disabled="loading" @click="handleSubmitTicket(true)">
          {{ $t('ji-xu-ti-jiao') }}
        </Button>
        <Button :disabled="loading" @click="handleCloseValidationResult">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
  </div>
</template>
<script lang="js">
import { DEFAULT_SQL_FILE_MAX_MB } from '@/components/function/sqlFileUpload';
import DsSelect from '@/views/ticket/components/DsSelect';
import TicketEditor from '@/components/editor/TicketEditor';
import ImportPanel from './ImportPanel.vue';
import {
  buildTableExportSelectSql,
  hasTableExportTicketQuery,
  parseTableExportTicketQuery,
  resolveDialectQualifier
} from '@/views/ticket/tableExportPrefill';
import { RULE_WARN_LEVEL } from '@/utils';
import { mapGetters, mapState } from 'vuex';

export default {
  name: 'Ticket',
  components: {
    ImportPanel,
    TicketEditor,
    DsSelect
  },
  computed: {
    ...mapState(['dmGlobalSetting']),
    ...mapGetters(['hasCatalogAndSchema']),
    isExport() {
      return this.ticketData.purpose === 'EXPORT';
    },
    importTargetReady() {
      return Boolean(this.ticketData.schema || this.instanceOnly);
    },
    tablePickerLevels() {
      if (this.prefillLoading || this.ticketData.purpose !== 'IMPORT' || !this.showImportTable || !this.ticketData.schema) return null;
      return this.importLevels;
    },
    importLevels() {
      const { envId, instanceId, catalog, schema, dataSourceType } = this.ticketData;
      const path = [envId, instanceId];
      if (catalog && this.hasCatalogAndSchema(dataSourceType)) path.push(catalog);
      if (schema) path.push(schema);
      return path;
    },
    sqlFileMaxMegaByte() {
      return this.dmGlobalSetting?.sqlFileMaxSize || DEFAULT_SQL_FILE_MAX_MB;
    },
    hasError() {
      return this.noPassedRuleList.some((rule) => rule.ruleLevel !== 'SUGGEST');
    },
    canFilterValidationResults() {
      return this.hasError && this.noPassedRuleList.some((rule) => rule.ruleLevel === 'SUGGEST');
    },
    filteredValidationResults() {
      if (this.showCheckedOnlyError) {
        return this.noPassedRuleList.filter((rule) => rule.ruleLevel !== 'SUGGEST');
      }
      return this.noPassedRuleList;
    },
    validationResultColumns() {
      const columns = [
        {
          title: this.$t('deng-ji'),
          slot: 'warnLevel',
          width: 90
        },
        {
          title: this.$t('ming-cheng'),
          key: 'name',
          width: 200
        },
        {
          title: this.$t('wei-gui-ti-shi'),
          key: 'desc'
        }
      ];

      const dsConfig = this.dmGlobalSetting?.dsSettingDef?.[this.ticketData.dataSourceType];
      if (dsConfig?.features?.FUNC_LINES_SUPPORT === true) {
        columns.push({
          title: this.$t('hang-hao'),
          slot: 'lines',
          width: 120
        });
      }

      return columns;
    },
    prefillRouteKey() {
      const query = this.$route.query || {};
      return JSON.stringify([
        query.sourceTicketId || '',
        query.purpose || '',
        query.instanceId || '',
        query.catalog || '',
        query.schema || '',
        query.table || '',
        query.dsType || ''
      ]);
    }
  },
  data() {
    return {
      importReady: null,
      importTables: [],
      tablesLoading: false,
      tablesRequest: 0,
      showImportTable: true,
      instanceOnly: false,
      prefillGeneration: 0,
      prefillLoading: Boolean(this.$route.query.sourceTicketId || hasTableExportTicketQuery(this.$route.query)),
      prefillError: false,
      showForceBtn: false,
      RULE_WARN_LEVEL,
      noPassedRuleList: [],
      showValidationResultModal: false,
      showRawSql: true,
      showCheckedOnlyError: false,
      checkedSql: '',
      loading: false,
      currentMethod: '',
      allDsList: [],
      allEnvList: [],
      templateList: [],
      personList: [],
      selectedDs: {},
      instanceRequiredError: false,
      ticketData: {
        ticketEnable: true,
        showCatalogSelect: false,
        showSchemaSelect: false,
        instanceId: undefined,
        catalog: '',
        schema: '',
        approvalType: 'Internal',
        immediately: 'immediately',
        dataSourceType: 'MySQL',
        envId: '',
        approPersonUids: [],
        purpose: 'EXECUTE',
        importTable: '',
        exportFormat: 'CSV',
        ticketTitle: ''
      },
      ticketRuleValidate: {
        ticketTitle: [
          {
            required: true,
            message: this.$t('biao-ti-bu-neng-wei-kong'),
            trigger: 'blur'
          }
        ],
        description: [
          {
            required: true,
            message: this.$t('xu-qiu-miao-shu-bu-neng-wei-kong'),
            trigger: 'blur'
          }
        ]
      }
    };
  },
  watch: {
    importLevels() {
      if (!this.prefillLoading) this.ticketData.importTable = '';
    },
    tablePickerLevels() {
      this.loadImportTables();
    },
    'ticketData.purpose'() {
      this.showImportTable = true;
      this.importReady = null;
      this.showForceBtn = false;
    },
    prefillRouteKey() {
      this.importReady = null;
      this.initializeForm();
    }
  },
  async mounted() {
    window.addEventListener('resize', this.handleWindowResize);
    const generation = this.prefillGeneration + 1;
    await this.initializeForm();
    if (generation === this.prefillGeneration) this.initializeHeights();
  },
  beforeUnmount() {
    this.prefillGeneration++;
    window.removeEventListener('resize', this.handleWindowResize);
  },
  methods: {
    async initializeForm() {
      const generation = this.prefillGeneration + 1;
      Object.assign(this.$data, this.$options.data.call(this), { prefillGeneration: generation });
      this.ticketData.ticketTitle = `${this.$t('gong-dan')}${new Date().getTime()}`;
      if (this.$route.query.sourceTicketId) {
        await this.loadSimilarTicket();
      } else if (hasTableExportTicketQuery(this.$route.query)) {
        await this.loadExportPrefill();
      } else {
        await this.listAllDs();
        if (generation !== this.prefillGeneration) return;
        await this.$refs.rawSqlEditor.createEditor();
        if (generation === this.prefillGeneration) this.$refs.rawSqlEditor.setSql('');
      }
    },
    async selectTargetLevels(targetCatalog, targetSchema, generation) {
      if (this.ticketData.showCatalogSelect) {
        const catalogList = this.selectedDs.CATALOG_LIST || [];
        const catalog = catalogList.find((item) => item.objName === targetCatalog);
        if (catalog) {
          this.ticketData.catalog = catalog.objName;
          await this.listLevels(catalog.levels);
          if (generation !== this.prefillGeneration) return;
        }
      }
      if (this.ticketData.showSchemaSelect && targetSchema) {
        const schemaList = this.selectedDs.SCHEMA_LIST || [];
        if (schemaList.some((item) => item.objName === targetSchema)) {
          this.ticketData.schema = targetSchema;
        }
      }
    },
    async loadExportPrefill() {
      const generation = this.prefillGeneration;
      const prefill = parseTableExportTicketQuery(this.$route.query);
      if (!prefill) {
        return;
      }

      this.prefillLoading = true;
      try {
        await this.listAllDs();
        if (generation !== this.prefillGeneration) return;

        this.ticketData.purpose = prefill.purpose;
        this.ticketData.exportFormat = 'CSV';
        this.ticketData.description = this.$t(prefill.purpose === 'IMPORT' ? 'imp-description' : 'ticket-export-table-description', {
          table: prefill.table
        });

        const ds = this.allDsList.find((item) => String(item.objId) === String(prefill.instanceId));
        const resolvedDsType = ds?.objAttr?.dsType || prefill.dsType;
        if (ds?.objAttr?.dsType) {
          this.ticketData.dataSourceType = ds.objAttr.dsType;
        }

        const qualifier = resolveDialectQualifier(this.dmGlobalSetting?.dsSettingDef, resolvedDsType);
        const exportSql = buildTableExportSelectSql({
          schema: prefill.schema,
          table: prefill.table,
          leftQualifier: qualifier.left,
          rightQualifier: qualifier.right
        });

        await this.$nextTick();
        await this.$refs.rawSqlEditor.createEditor();
        if (generation !== this.prefillGeneration) return;
        this.$refs.rawSqlEditor.setSql(prefill.purpose === 'IMPORT' ? '' : exportSql);

        if (ds) {
          this.ticketData.instanceId = ds.objId;
          await this.handleChangeInstance(null, true);
          if (generation !== this.prefillGeneration) return;
          if (this.ticketData.ticketEnable) {
            await this.selectTargetLevels(prefill.catalog, prefill.schema, generation);
            if (generation === this.prefillGeneration && prefill.purpose === 'IMPORT' && this.ticketData.schema === prefill.schema) {
              this.ticketData.importTable = prefill.table;
            }
          }
        } else {
          this.$Message.warning(this.$t('ticket-export-target-unavailable'));
        }
      } finally {
        if (generation === this.prefillGeneration) {
          this.prefillLoading = false;
        }
      }
    },
    async loadSimilarTicket() {
      const generation = this.prefillGeneration;
      const sourceTicketId = this.$route.query.sourceTicketId;
      this.prefillLoading = true;
      this.prefillError = true;
      try {
        await this.listAllDs();
        if (generation !== this.prefillGeneration) return;
        const [baseRes, detailRes] = await Promise.all([
          this.$services.rdpTicketQueryTicketBaseInfo({ data: { ticketId: sourceTicketId } }),
          this.$services.dmTicketQueryQueryTicketDetail({ data: { ticketId: sourceTicketId } })
        ]);
        if (generation !== this.prefillGeneration || !baseRes.success || !detailRes.success) return;
        const source = baseRes.data;
        if (!['DM_QUERY', 'DM_CHANGE'].includes(source.approBiz) || detailRes.data?.contentType !== 'INLINE') return;
        const firstPage = await this.$services.dmTicketPreviewApprovalSql({
          data: { ticketId: sourceTicketId, startLine: 1, lineCount: 1000 }
        });
        if (generation !== this.prefillGeneration || !firstPage.success) return;
        const chunks = [firstPage.data.content || ''];
        for (let startLine = 1001; startLine <= firstPage.data.totalLines; startLine += 4000) {
          if (generation !== this.prefillGeneration) return;
          const requests = [];
          for (let offset = 0; offset < 4 && startLine + offset * 1000 <= firstPage.data.totalLines; offset++) {
            requests.push(
              this.$services.dmTicketPreviewApprovalSql({
                data: { ticketId: sourceTicketId, startLine: startLine + offset * 1000, lineCount: 1000 }
              })
            );
          }
          const pages = await Promise.all(requests);
          if (generation !== this.prefillGeneration || pages.some((page) => !page.success)) return;
          chunks.push(...pages.map((page) => page.data.content || ''));
        }
        if (source.approBiz === 'DM_QUERY') {
          this.ticketData.purpose = detailRes.data.purpose;
          if (detailRes.data.purpose === 'EXPORT') {
            this.ticketData.exportFormat = detailRes.data.exportFormat;
          }
        }
        this.ticketData.ticketTitle = source.ticketTitle;
        this.ticketData.description = source.description;
        await this.$nextTick();
        await this.$refs.rawSqlEditor.createEditor();
        if (generation !== this.prefillGeneration) return;
        this.$refs.rawSqlEditor.setSql(chunks.join('\n'));

        const ds = this.allDsList.find((item) => String(item.objId) === String(source.dataSourceId));
        if (ds) {
          this.ticketData.instanceId = ds.objId;
          await this.handleChangeInstance(null, true);
          if (generation !== this.prefillGeneration) return;
          const levels = source.targetInfo.split('/').slice(2);
          let schema = levels[0];
          if (this.ticketData.showCatalogSelect) {
            const catalog = this.selectedDs.CATALOG_LIST.find((item) => item.objName === levels[0]);
            if (catalog) {
              this.ticketData.catalog = catalog.objName;
              await this.listLevels(catalog.levels);
              if (generation !== this.prefillGeneration) return;
            }
            schema = levels[1];
          }
          if (this.ticketData.showSchemaSelect && this.selectedDs.SCHEMA_LIST.some((item) => item.objName === schema)) {
            this.ticketData.schema = schema;
          }
        } else {
          this.$Message.warning(this.$t('ticket-similar-target-unavailable'));
        }
        this.prefillError = false;
      } catch {
        return;
      } finally {
        if (generation === this.prefillGeneration) this.prefillLoading = false;
      }
    },
    initializeHeights() {
      this.$nextTick(() => {
        this.layoutEditors();
      });
    },

    layoutEditors() {
      const editors = [this.$refs.rawSqlEditor];
      editors.forEach((editor) => {
        editor?.monacoEditor?.layout();
      });
    },

    handleWindowResize() {
      this.layoutEditors();
    },

    handleCloseValidationResult() {
      this.showValidationResultModal = false;
      this.showForceBtn = false;
      this.noPassedRuleList = [];
    },
    async loadImportTables(refreshCache = false) {
      const levels = this.tablePickerLevels;
      const request = ++this.tablesRequest;
      this.importTables = [];
      this.tablesLoading = Boolean(levels);
      if (!levels) return;
      try {
        const res = await this.$services.dmTicketListImportTables({ data: { levels, refreshCache } });
        if (request !== this.tablesRequest || levels !== this.tablePickerLevels || !res.success) return;
        this.importTables = res.data;
        if (!this.importTables.includes(this.ticketData.importTable)) this.ticketData.importTable = '';
      } finally {
        if (request === this.tablesRequest) this.tablesLoading = false;
      }
    },
    handleCatalogChange(isRefreshCache = false) {
      if (this.prefillLoading) return;
      this.ticketData.schema = '';
      this.ticketData.showSchemaSelect = false;
      this.selectedDs.SCHEMA_LIST = [];
      const selectCatalog = this.selectedDs.CATALOG_LIST?.find((catalog) => catalog.objName === this.ticketData.catalog);
      if (selectCatalog) this.listLevels(selectCatalog.levels, isRefreshCache);
    },
    async listAllDs() {
      const generation = this.prefillGeneration;
      const [dsRes, envRes] = await Promise.all([
        this.$services.dmTicketListDsInsLevels(),
        this.$services.rdpDsEnvList({
          data: {}
        })
      ]);
      if (generation !== this.prefillGeneration) return;
      if (envRes.success) {
        this.allEnvList = envRes.data;
      }
      if (dsRes.success) {
        this.allDsList = dsRes.data.map((ds) => ({
          ...ds,
          levels: [ds.objAttr.dsEnvId, ds.objId]
        }));
      }
    },
    async listLevels(levels, isRefreshCache = false) {
      const generation = this.prefillGeneration;
      const selectedDs = this.selectedDs;
      const res = await this.$services.dmTicketListDbLevels({
        data: {
          levels,
          refreshCache: isRefreshCache
        }
      });

      if (generation !== this.prefillGeneration || selectedDs !== this.selectedDs) return;
      if (levels.length > 2 && this.ticketData.catalog !== levels[2]) return;
      if (res.success) {
        this.instanceOnly = levels.length === 2 && !res.data?.length;
        if (res.data && res.data.length) {
          if (res.data[0].objType === 'SCHEMA') {
            this.ticketData.showSchemaSelect = true;
            this.selectedDs[`${res.data[0].objType}_LIST`] = res.data.map((schema) => ({
              ...schema,
              levels: [...levels, schema.objName]
            }));
          }

          if (res.data[0].objType === 'CATALOG') {
            this.ticketData.schema = '';
            this.ticketData.showCatalogSelect = true;
            this.selectedDs[`${res.data[0].objType}_LIST`] = res.data.map((catalog) => ({
              ...catalog,
              levels: [...levels, catalog.objName]
            }));
          }
        }
      }

      if (res.code === '10201') {
        this.$Message.error(res.msg);
      }
    },
    async handleSubmitTicket(force = false) {
      if (this.loading) {
        return;
      }

      this.showCheckedOnlyError = false;
      if (!this.ticketData.instanceId) {
        this.instanceRequiredError = true;
        this.$Message.error(this.$t('qing-xuan-ze-shu-ju-yuan-shi-li'));
        return;
      }
      const importing = this.ticketData.purpose === 'IMPORT';
      if (importing && !this.importReady) return;
      this.loading = true;

      try {
        await this.$refs.ticketContent.validate();
        const dbLevels = [this.ticketData.envId, this.ticketData.instanceId];

        if (this.ticketData.catalog && this.hasCatalogAndSchema(this.ticketData.dataSourceType)) {
          dbLevels.push(this.ticketData.catalog);
        }

        if (this.ticketData.schema) {
          dbLevels.push(this.ticketData.schema);
        }

        const data = {
          approvalType: this.ticketData.approvalType,
          dbLevels,
          purpose: this.ticketData.purpose,
          contentType: importing ? 'ATTACHMENT' : 'INLINE',
          rawSql: importing ? null : this.$refs.rawSqlEditor.getSql(),
          description: this.ticketData.description,
          ticketTitle: this.ticketData.ticketTitle,
          immediately: this.ticketData.immediately === 'immediately',
          templateIdentity: '',
          approTemplateName: '',
          force
        };

        if (this.isExport) {
          data.exportFormat = this.ticketData.exportFormat;
        }

        if (importing) {
          if (!this.importReady) return;
          Object.assign(data, this.importReady);
        }
        const res = await this.$services.dmTicketCreate({ data });
        if (res.success) {
          if (res.data.failure || res.data.confirm) {
            this.showForceBtn = false;
            if (res.data.confirm && !res.data.failure) {
              this.showForceBtn = true;
              if (force) {
                // Forced surrender, no obstruction rules.
                this.noPassedRuleList = [];
                this.showValidationResultModal = false;
                this.showForceBtn = false;
                await this.$router.push({ path: `/ticket/${res.data.ticketId}` });
                return;
              }
            }
            this.noPassedRuleList = res.data.checkedVOS;
            this.showValidationResultModal = this.noPassedRuleList.length > 0;
          } else {
            this.noPassedRuleList = [];
            this.showValidationResultModal = false;
            this.showForceBtn = false;
            await this.$router.push({ path: `/ticket/${res.data.ticketId}` });
          }
        } else if (res.code === '20001') {
          this.$confirmAction({
            title: this.$t('gong-dan-yi-chang-ti-shi'),
            content: res.msg,
            okText: this.$t('qiang-zhi-ti-jiao'),
            cancelText: this.$t('qu-xiao'),
            onOk: () => {
              this.handleSubmitTicket(true);
            }
          });
        }
      } catch {
        return;
      } finally {
        this.loading = false;
      }
    },
    async listDsSchema() {
      const res = await this.$services.dmDataSourceSchemaListSchemas({
        data: {
          dataSourceId: this.ticketData.instanceId,
          parentData: this.ticketData.database,
          useVisibility: true
        }
      });
      if (res.success) {
        this.ticketData.schemaList = res.data;
        this.ticketData = { ...this.ticketData };
      }
    },
    async listSchemaFirstLevel() {
      const res = await this.$services.dmDataSourceSchemaListFirstLevel({
        data: {
          dataSourceId: this.ticketData.instanceId,
          useVisibility: true
        },
        page: 'ticket'
      });
      if (res.success) {
        this.ticketData.dbList = res.data.nameList;
        this.ticketData.hasNextLevel = res.data.hasNextLevel;
        this.ticketData = { ...this.ticketData };
      }
      this.currentMethod = 'listFirstLevel';
    },
    async handleChangeInstance(e, restoring = false) {
      if (this.prefillLoading && !restoring) return;
      const generation = this.prefillGeneration;
      const instanceId = this.ticketData.instanceId;
      this.instanceRequiredError = false;
      this.instanceOnly = false;
      this.ticketData.database = null;
      this.ticketData.catalog = '';
      this.ticketData.schema = null;
      this.ticketData.showCatalogSelect = false;
      this.ticketData.showSchemaSelect = false;
      this.selectedDs = {};
      if (!instanceId) return;
      this.allDsList.forEach((ds) => {
        if (ds.objId === this.ticketData.instanceId) {
          this.selectedDs = ds;
          this.ticketData.dataSourceType = ds.objAttr.dsType;
          this.ticketData.envId = ds.objAttr.dsEnvId;
        }
      });

      const res = await this.$services.dmEnvParamFetchTicketParamForSec({
        data: {
          envId: this.ticketData.envId,
          paramKey: 'ticket_info'
        },
        page: 'ticket'
      });
      if (generation !== this.prefillGeneration || instanceId !== this.ticketData.instanceId) return;
      if (res.success && res.data) {
        this.ticketData.ticketEnable = res.data.openTicket;
      } else {
        this.ticketData.ticketEnable = true;
      }
      if (this.ticketData.ticketEnable) {
        await this.listLevels(this.selectedDs.levels);
      } else {
        this.ticketData.showCatalogSelect = false;
        this.ticketData.showSchemaSelect = false;
      }
    },
    restoreLevel(type, value) {
      let selectCatalog;
      if (type === 'schema') {
        selectCatalog = this.selectedDs.CATALOG_LIST?.find((catalog) => catalog.objName === this.ticketData.catalog);
      } else if (type === 'catalog') {
        selectCatalog = this.selectedDs.CATALOG_LIST?.find((catalog) => catalog.objName === value);
      }
      this.listLevels(selectCatalog?.levels || this.selectedDs.levels, true);
      this.$Message.success(this.$t('shua-xin-cheng-gong'));
      setTimeout(() => {
        if (type === 'schema') this.ticketData.schema = value;
        if (type === 'catalog') this.ticketData.catalog = value;
      }, 0);
    },
    restoreSchema(data) {
      this.restoreLevel('schema', data);
    },
    restoreCatalog(data) {
      this.restoreLevel('catalog', data);
    },
    formatRuleLocations(rule) {
      const lines = rule.lines || [];
      const locations = lines.join(', ');
      if (rule.hitCount > lines.length) {
        return `${locations} ${this.$t('ticket-rule-location-total', { count: rule.hitCount })}`.trim();
      }
      return locations;
    }
  }
};
</script>
<style lang="less">
.ticket-create-container {
  position: relative;
  display: flex;
  flex-direction: column;
  flex: 1;
  min-height: 0;
  overflow: hidden;

  .similar-ticket-notice {
    flex: none;
    margin: 16px 24px 0;
  }

  .create-content-container {
    flex: 1;
    display: flex;
    min-height: 0;
    overflow: hidden;
    padding: 16px 24px;
    gap: 24px;

    .create-ticket-editor {
      flex: 1;
      min-width: 0;
      min-height: 0;
      overflow: hidden;
      display: flex;
      flex-direction: column;

      .page-section__title {
        display: flex;
        align-items: center;
        gap: 9px;
        margin-bottom: 12px;
        color: var(--text-primary);
        font-size: 16px;
        font-weight: 500;
        line-height: 24px;

        &::before {
          content: '';
          width: 3px;
          height: 16px;
          border-radius: 2px;
          background: var(--primary-color);
        }
      }

      .create-ticket-editor-toolbar {
        flex-shrink: 0;
        padding-bottom: 24px;
      }

      .editor {
        display: flex;
        flex-direction: column;
        flex: 1;
        min-height: 0;
      }

      .ticket-sql-heading {
        display: flex;
        min-height: 32px;
        align-items: center;
        flex-wrap: wrap;
        gap: 8px 12px;
        margin-bottom: 12px;

        .page-section__title {
          margin: 0;
        }
      }

      .ticket-export-hint {
        color: var(--text-secondary);
        cursor: help;
      }

      .ticket-export-format {
        display: flex;
        align-items: center;
        gap: 8px;
        margin-left: auto;

        .ant-select {
          width: 144px;
        }
      }

      .sql-editor-content {
        flex: 1;
        min-height: 0;
        border: 1px solid var(--border-primary);
        border-radius: 6px;
        overflow: hidden;
      }
    }

    .create-ticket-content {
      width: 320px;
      flex-shrink: 0;
      background: var(--bg-secondary);
      padding: 24px;
      border-radius: 10px;
      overflow-y: auto;

      .ticket-purpose-radio-group {
        display: flex;
        flex-direction: column;
        gap: 8px;
      }

      .ticket-template-container {
        .ticket-from {
          display: inline-block;
        }

        .ivu-select {
          display: inline-block;
        }
      }

      .create-ticket-form-btn {
        margin-top: 24px;

        button {
          margin-right: 12px;
        }
      }
    }
  }
}

@media (max-width: 767px) {
  .ticket-create-container .create-content-container {
    flex-direction: column;
    overflow-y: auto;
    padding: 16px;
    gap: 16px;

    .create-ticket-editor {
      flex: none;

      .editor {
        flex: none;
      }

      .sql-editor-content {
        flex: none;
        height: clamp(240px, 36vh, 360px);
      }

      .ticket-export-format .ant-select {
        width: 128px;
      }
    }

    .create-ticket-content {
      width: auto;
      padding: 16px;
      overflow: visible;
    }
  }
}

.ticket-rule-validation-modal {
  .validation-result-toolbar {
    display: flex;
    justify-content: flex-end;
    margin-bottom: 8px;
  }
}

.lines-cell {
  display: block;
  width: 100px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
