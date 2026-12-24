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
          <div class="create-ticket-editor-operator">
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
            ></DsSelect>
          </div>
          <div class="sql-mode-actions">
            <Button size="small" :type="contentType === 'INLINE' ? 'primary' : 'default'" @click="switchToInline">
              {{ $t('ticket-sql-online-edit') }}
            </Button>
            <Button size="small" :type="contentType === 'ATTACHMENT' ? 'primary' : 'default'" @click="handleAttachmentModeAction">
              {{ $t(contentType === 'ATTACHMENT' && sqlAttachment ? 'ticket-sql-reupload' : 'ticket-sql-file-upload') }}
            </Button>
          </div>
        </div>
        <div class="editor">
          <div class="collapse raw">
            <div v-if="contentType === 'ATTACHMENT' && sqlAttachment" class="sql-file-meta">
              <span class="sql-file-name">{{ sqlAttachment.fileName }}</span>
              <span>{{ formatFileSize(sqlAttachment.fileSize) }}</span>
              <span>{{ $t('ticket-sql-readonly') }}</span>
            </div>
            <div v-if="partialSqlNotice && contentType === 'INLINE'" class="partial-sql-notice">
              <span>{{ $t('ticket-sql-partial-loaded') }}</span>
              <button type="button" @click="partialSqlNotice = false" :aria-label="$t('guan-bi')">
                <Icon type="md-close" />
              </button>
            </div>
            <div class="content sql-editor-content" @wheel="handlePreviewWheel">
              <ticket-editor
                ref="rawSqlEditor"
                :data-source-type="ticketData.dataSourceType"
                :read-only="contentType === 'ATTACHMENT'"
                :virtual-scroll-mode="contentType === 'ATTACHMENT'"
              />
              <input
                v-if="contentType === 'ATTACHMENT' && sqlAttachment"
                v-model.number="previewStartLine"
                class="virtual-scrollbar"
                type="range"
                min="1"
                :max="previewMaxStartLine"
                step="1"
                :aria-label="$t('ticket-sql-virtual-scrollbar')"
                aria-orientation="vertical"
                @input="schedulePreview"
              />
            </div>
          </div>
        </div>
      </div>
      <div class="create-ticket-content">
        <a-form label-position="top" :labelCol="{ span: 24 }" :label-wrap="true" :model="ticketData" :rules="ticketRuleValidate" ref="ticketContent">
          <a-form-item :label="$t('ticket-purpose')" name="purpose">
            <RadioGroup v-model="ticketData.purpose" vertical class="ticket-purpose-radio-group" @on-change="handleCloseValidationResult">
              <Radio :label="'EXECUTE'">{{ $t('ticket-purpose-execute') }}</Radio>
              <Radio :label="'EXPORT'">{{ $t('shu-ju-dao-chu') }}</Radio>
            </RadioGroup>
          </a-form-item>
          <a-form-item v-if="ticketData.purpose === 'EXPORT'" name="exportFormat">
            <template #label>
              <span class="ticket-export-format-label">
                {{ $t('dao-chu-ge-shi') }}
                <Poptip trigger="click" transfer popper-class="description-popup" :content="$t('ticket-export-hint')">
                  <button type="button" class="ticket-export-hint-btn" :aria-label="$t('shuo-ming')" @click.prevent>
                    <Icon type="ios-help-circle-outline" :size="16" />
                  </button>
                </Poptip>
              </span>
            </template>
            <a-select v-model:value="ticketData.exportFormat">
              <a-select-option v-for="format in ['CSV', 'SQL', 'JSON', 'XLSX']" :key="format" :value="format">
                {{ $t('ticket-export-format.' + format) }}
              </a-select-option>
            </a-select>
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
            :disabled="loading || prefillLoading || prefillError || !ticketData.ticketEnable"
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
    <SqlFileUploadModal v-model="showSqlUploadModal" :loading="sqlUploading" :max-mega-byte="sqlFileMaxMegaByte" @confirm="uploadSqlFile" />
  </div>
</template>
<script lang="js">
import DsSelect from '@/views/ticket/components/DsSelect';
import TicketEditor from '@/components/editor/TicketEditor';
import SqlFileUploadModal from '@/components/function/SqlFileUploadModal.vue';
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
    TicketEditor,
    DsSelect,
    SqlFileUploadModal
  },
  computed: {
    ...mapState(['dmGlobalSetting']),
    ...mapGetters(['hasCatalogAndSchema']),
    sqlFileMaxMegaByte() {
      return this.dmGlobalSetting?.sqlFileMaxSize || 20;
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
    previewMaxStartLine() {
      return Math.max(1, this.previewTotalLines - this.previewLineCount + 1);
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
      contentType: 'INLINE',
      showSqlUploadModal: false,
      sqlUploading: false,
      sqlAttachment: null,
      previewStartLine: 1,
      previewTotalLines: 1,
      previewLineCount: 30,
      previewTimer: null,
      partialSqlNotice: false,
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
    prefillRouteKey() {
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
    clearTimeout(this.previewTimer);
    window.removeEventListener('resize', this.handleWindowResize);
  },
  methods: {
    async initializeForm() {
      const generation = this.prefillGeneration + 1;
      clearTimeout(this.previewTimer);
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

        this.ticketData.purpose = 'EXPORT';
        this.ticketData.exportFormat = 'CSV';
        this.ticketData.description = this.$t('ticket-export-table-description', { table: prefill.table });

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
        this.$refs.rawSqlEditor.setSql(exportSql);

        if (ds) {
          this.ticketData.instanceId = ds.objId;
          await this.handleChangeInstance(null, true);
          if (generation !== this.prefillGeneration) return;
          if (this.ticketData.ticketEnable) {
            await this.selectTargetLevels(prefill.catalog, prefill.schema, generation);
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
    openSqlUploadModal() {
      this.showSqlUploadModal = true;
    },
    async uploadSqlFile(files) {
      const file = files?.[0];
      if (!file || this.sqlUploading) {
        return;
      }

      this.sqlUploading = true;
      try {
        const data = new FormData();
        data.append('file', file);
        const res = await this.$services.dmTicketUploadSqlFile({
          data,
          headers: {
            'Content-Type': 'multipart/form-data'
          }
        });
        if (res.success) {
          this.sqlAttachment = res.data;
          this.contentType = 'ATTACHMENT';
          this.previewStartLine = 1;
          this.previewTotalLines = 1;
          this.partialSqlNotice = false;
          this.showSqlUploadModal = false;
          await this.$nextTick();
          await this.loadSqlPreview();
        }
      } finally {
        this.sqlUploading = false;
      }
    },
    async switchToInline() {
      if (this.contentType === 'INLINE') {
        return;
      }
      if (!this.sqlAttachment) {
        this.contentType = 'INLINE';
        return;
      }
      const res = await this.$services.dmTicketPreviewSqlFile({
        data: {
          attachmentId: this.sqlAttachment.attachmentId,
          startLine: 1,
          lineCount: 1000
        }
      });
      if (res.success) {
        this.contentType = 'INLINE';
        await this.$nextTick();
        this.$refs.rawSqlEditor?.setSql(res.data.content || '');
        this.partialSqlNotice = res.data.totalLines >= 1000;
      }
    },
    async switchToAttachment() {
      if (!this.sqlAttachment) {
        this.openSqlUploadModal();
        return;
      }
      this.contentType = 'ATTACHMENT';
      this.partialSqlNotice = false;
      await this.$nextTick();
      await this.loadSqlPreview();
    },
    async handleAttachmentModeAction() {
      if (this.contentType === 'ATTACHMENT' && this.sqlAttachment) {
        this.openSqlUploadModal();
        return;
      }
      await this.switchToAttachment();
    },
    schedulePreview() {
      clearTimeout(this.previewTimer);
      this.previewTimer = setTimeout(() => {
        this.loadSqlPreview();
      }, 120);
    },
    async loadSqlPreview() {
      if (this.contentType !== 'ATTACHMENT' || !this.sqlAttachment) {
        return;
      }
      const generation = this.prefillGeneration;
      const attachmentId = this.sqlAttachment.attachmentId;
      this.previewLineCount = this.$refs.rawSqlEditor?.getVisibleLineCount() || 30;
      const res = await this.$services.dmTicketPreviewSqlFile({
        data: {
          attachmentId: this.sqlAttachment.attachmentId,
          startLine: this.previewStartLine,
          lineCount: this.previewLineCount
        }
      });
      if (generation !== this.prefillGeneration || attachmentId !== this.sqlAttachment?.attachmentId) return;
      if (res.success) {
        this.previewStartLine = res.data.startLine || 1;
        this.previewTotalLines = res.data.totalLines || 1;
        this.$refs.rawSqlEditor?.setSql(res.data.content || '', res.data.startLine || 1);
      }
    },
    handlePreviewWheel(event) {
      if (this.contentType !== 'ATTACHMENT' || !this.sqlAttachment) {
        return;
      }
      event.preventDefault();
      const step = Math.max(1, Math.floor(this.previewLineCount / 3));
      const delta = event.deltaY > 0 ? step : -step;
      this.previewStartLine = Math.max(1, Math.min(this.previewMaxStartLine, this.previewStartLine + delta));
      this.schedulePreview();
    },
    formatFileSize(size) {
      if (size < 1024) {
        return `${size} B`;
      }
      if (size < 1024 * 1024) {
        return `${(size / 1024).toFixed(1)} KB`;
      }
      return `${(size / 1024 / 1024).toFixed(1)} MB`;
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
    handleCatalogChange(isRefreshCache = false) {
      if (this.prefillLoading) return;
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
      if (res.success) {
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
      if (this.contentType === 'ATTACHMENT' && !this.sqlAttachment) {
        this.$Message.error(this.$t('ticket-sql-select-file'));
        return;
      }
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
          contentType: this.contentType,
          attachmentId: this.contentType === 'ATTACHMENT' ? this.sqlAttachment.attachmentId : null,
          rawSql: this.contentType === 'INLINE' && this.$refs.rawSqlEditor ? this.$refs.rawSqlEditor?.getSql() : null,
          description: this.ticketData.description,
          ticketTitle: this.ticketData.ticketTitle,
          immediately: this.ticketData.immediately === 'immediately',
          templateIdentity: '',
          approTemplateName: '',
          force
        };

        if (this.ticketData.purpose === 'EXPORT') {
          data.exportFormat = this.ticketData.exportFormat;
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
          this.$Modal.confirm({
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

      .create-ticket-editor-toolbar {
        flex-shrink: 0;
        padding-bottom: 16px;
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 16px;

        .create-ticket-editor-operator {
          min-width: 0;
        }

        .sql-mode-actions {
          flex: none;
          display: flex;
          align-items: center;
          gap: 8px;
        }
      }

      .editor {
        flex: 1;
        min-height: 0;
        display: flex;
        flex-direction: column;

        .collapse {
          display: flex;
          flex-direction: column;
          min-height: 0;

          &.raw {
            flex: 1;
            min-height: 200px;
            overflow: hidden;
          }

          .title {
            position: relative;
            height: 36px;
            display: flex;
            align-items: center;
            margin-bottom: 8px;
            padding-left: 12px;
            font-size: 14px;
            font-weight: 500;
            color: #181d26;

            &::before {
              content: '';
              position: absolute;
              top: 50%;
              left: 0;
              width: 3px;
              height: 14px;
              border-radius: 2px;
              background: #18b566;
              transform: translateY(-50%);
            }
          }

          .sql-file-meta {
            flex: none;
            display: flex;
            min-width: 0;
            min-height: 36px;
            align-items: center;
            gap: 12px;
            padding: 0 12px;
            margin-bottom: 8px;
            background: var(--bg-secondary, #f8fafc);
            color: var(--text-secondary, #707070);
            font-size: 13px;
            font-weight: 400;

            .sql-file-name {
              max-width: 320px;
              overflow: hidden;
              text-overflow: ellipsis;
              white-space: nowrap;
            }
          }

          .partial-sql-notice {
            flex: none;
            min-height: 36px;
            display: flex;
            align-items: center;
            gap: 12px;
            padding: 8px 12px;
            margin-bottom: 8px;
            background: var(--bg-secondary, #f8fafc);
            color: var(--text-primary, #333840);
            font-size: 13px;

            button {
              margin-left: auto;
              border: 0;
              background: transparent;
              cursor: pointer;
              color: var(--text-secondary, #41454d);
            }
          }

          .content {
            flex: 1;
            min-height: 0;
            border: 1px solid #eaeaea;
            border-radius: 6px;
            overflow: hidden;
          }

          .sql-editor-content {
            position: relative;

            .virtual-scrollbar {
              position: absolute;
              z-index: 3;
              top: 8px;
              right: 4px;
              width: 14px;
              height: calc(100% - 16px);
              margin: 0;
              writing-mode: vertical-lr;
              direction: ltr;
              appearance: none;
              background: transparent;
              cursor: pointer;

              &::-webkit-slider-runnable-track {
                width: 10px;
                height: 100%;
                background: transparent;
              }

              &::-webkit-slider-thumb {
                width: 10px;
                height: 20px;
                border: 0;
                border-radius: 0;
                appearance: none;
                background: rgba(100, 100, 100, 0.45);
              }

              &::-moz-range-track {
                width: 10px;
                background: transparent;
              }

              &::-moz-range-thumb {
                width: 10px;
                height: 20px;
                border: 0;
                border-radius: 0;
                background: rgba(100, 100, 100, 0.45);
              }

              &:hover::-webkit-slider-thumb {
                background: rgba(100, 100, 100, 0.7);
              }

              &:hover::-moz-range-thumb {
                background: rgba(100, 100, 100, 0.7);
              }
            }
          }
        }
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

      .ticket-export-format-label {
        display: inline-flex;
        align-items: center;
        gap: 4px;
      }

      .ticket-export-hint-btn {
        display: inline-flex;
        align-items: center;
        justify-content: center;
        padding: 0;
        border: 0;
        background: transparent;
        color: var(--text-secondary);
        cursor: pointer;
        line-height: 1;

        &:hover {
          color: var(--primary-color);
        }

        &:focus-visible {
          outline: 2px solid var(--primary-color);
          outline-offset: 2px;
          border-radius: 50%;
        }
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

@media (max-width: 1279px) {
  .ticket-create-container .create-content-container .create-ticket-editor .create-ticket-editor-toolbar {
    flex-wrap: wrap;

    .ticket-ds-select {
      flex-wrap: wrap;
      gap: 8px 0;
    }

    .sql-mode-actions {
      flex-wrap: wrap;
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
      min-height: 360px;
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
