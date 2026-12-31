<template>
  <a-form class="import-panel" :class="{ 'import-panel--sql': format === 'SQL' }" layout="vertical" :aria-busy="!!uploading" @submit.prevent>
    <div class="page-section__title">{{ $t('imp-source') }}</div>
    <div class="import-file" :class="{ 'has-file': file }">
      <template v-if="file">
        <FileOutlined class="import-file__icon" />
        <div class="import-file__info">
          <div>{{ file.name }}</div>
          <div class="import-file__meta" role="status">{{ fileSummary }}</div>
        </div>
      </template>
      <a-upload :type="file ? 'select' : 'drag'" accept=".csv,.sql,.json,.xlsx" :show-upload-list="false" :before-upload="choose">
        <span v-if="file" class="import-file__replace">{{ $t('imp-create-replace') }}</span>
        <div v-else class="import-file__drop">
          <CloudUploadOutlined class="import-file__icon" />
          <div>
            {{ $t('imp-drop') }}
            <span class="import-file__choose">{{ $t('xuan-ze-wen-jian') }}</span>
          </div>
          <div class="import-file__meta">{{ $t('imp-formats', { size: limit }) }}</div>
        </div>
      </a-upload>
      <Button v-if="file" type="text" class="import-file__remove" @click="removeFile">{{ $t('yi-chu') }}</Button>
    </div>
    <a-alert v-if="uploadFailed" type="error" show-icon :message="$t('imp-upload-failed')">
      <template #action>
        <Button type="text" @click="upload">{{ $t('zhong-shi') }}</Button>
      </template>
    </a-alert>
    <template v-if="draft && format === 'SQL'">
      <div class="page-section__title">{{ format }}</div>
      <ReadOnlyEditor
        v-if="sqlText"
        :key="draft.attachmentId"
        :text="sqlText"
        :ds-type="dataSourceType"
        :always-consume-mouse-wheel="false"
        wrap-lines
        @reach-bottom="loadSql"
      />
      <a-alert v-if="sqlFailed" type="error" show-icon :message="$t('imp-detail-load-failed')">
        <template #action>
          <Button type="text" @click="loadSql">{{ $t('zhong-shi') }}</Button>
        </template>
      </a-alert>
    </template>
    <a-form-item v-if="draft && format === 'XLSX'" :label="$t('imp-sheets')">
      <a-space direction="vertical">
        <a-alert v-if="!draft.report.rowCount" type="info" show-icon :message="$t('imp-pick-header')" />
        <a-space v-for="sheet in sheets" :key="sheet.name" class="import-sheet" wrap>
          <a-checkbox v-model:checked="sheet.enabled">
            {{ sheet.name }} {{ draft.report.hiddenSheets.includes(sheet.name) ? $t('imp-hidden-sheet') : '' }}
          </a-checkbox>
          <label>
            {{ $t('imp-header') }}
            <a-input-number v-model:value="sheet.header" :disabled="!sheet.enabled" :min="1" :max="1048576" :precision="0" />
          </label>
        </a-space>
        <Button
          v-if="sheetsChanged || !draft.report.rowCount"
          :loading="!!uploading"
          :disabled="!!uploading || !sheets.some((s) => s.enabled) || sheets.some((s) => s.enabled && !s.header)"
          @click="upload"
        >
          {{ $t('imp-apply') }}
        </Button>
        <span v-if="canMap && draft.report.hiddenRows">{{ $t('imp-hidden-rows', { n: draft.report.hiddenRows }) }}</span>
      </a-space>
    </a-form-item>
    <div v-if="canMap && !targetTable" class="import-file__meta">{{ $t('qing-xuan-ze-mu-biao-biao') }}</div>
    <div v-if="canMap && targetTable" class="page-section__title">{{ $t('imp-mapping') }}</div>
    <Table v-if="canMap && targetTable" class="import-mapping" row-key="source" :columns="columns" :data="pagePairs">
      <template #source="{ row }">
        <del v-if="!row.target">{{ row.source }}</del>
        <template v-else>{{ row.source }}</template>
      </template>
      <template #target="{ row }">
        <Input v-model.trim="row.target" :aria-label="$t('imp-to', { name: row.source })" :placeholder="$t('yi-hu-lve')" autocomplete="off" />
      </template>
    </Table>
    <Page v-if="canMap && targetTable && pairs.length > pageSize" v-model="mappingPage" :total="pairs.length" :page-size="pageSize" size="small" />
  </a-form>
</template>

<script>
import ReadOnlyEditor from '@/components/editor/ReadOnlyEditor';
import { InputNumber as AInputNumber, Space as ASpace, Upload } from 'ant-design-vue';
import { CloudUploadOutlined, FileOutlined } from '@ant-design/icons-vue';
import { formatSqlFileSize } from '@/components/function/sqlFileUpload';

export default {
  name: 'ImportPanel',
  components: { AInputNumber, ASpace, CloudUploadOutlined, FileOutlined, ReadOnlyEditor },
  props: {
    targetReady: Boolean,
    targetTable: { type: String, required: true },
    dataSourceType: String,
    limit: { type: Number, required: true }
  },
  emits: ['ready', 'show-target'],
  data() {
    return {
      file: null,
      format: '',
      draft: null,
      pairs: [],
      mappingPage: 1,
      pageSize: 10,
      uploadFailed: false,
      sheets: [],
      appliedSheets: '',
      sqlRequest: null,
      sqlText: '',
      sqlFailed: false,
      nextLine: 1,
      uploading: null
    };
  },
  computed: {
    fileSummary() {
      const parts = [formatSqlFileSize(this.file.size)];
      if (this.uploading) {
        parts.push(this.$t('imp-reading'));
      } else if (this.canMap) {
        parts.push(this.$t('imp-row-count', { n: this.draft.report.rowCount }));
        parts.push(this.$t('imp-create-columns', { used: this.mappedCount, total: this.pairs.length }));
      }
      return parts.join(' · ');
    },
    columns() {
      return [
        { title: this.$t('imp-create-from'), slot: 'source', width: '32%' },
        { title: this.$t('imp-create-to'), slot: 'target' }
      ];
    },
    sheetsChanged() {
      return this.format === 'XLSX' && this.appliedSheets !== JSON.stringify(this.sheets);
    },
    canMap() {
      return !!this.draft?.report?.rowCount && !this.sheetsChanged;
    },
    pagePairs() {
      const start = (this.mappingPage - 1) * this.pageSize;
      return this.pairs.slice(start, start + this.pageSize);
    },
    mappedCount() {
      return this.pairs.filter((pair) => pair.target).length;
    },
    submission() {
      if (this.uploading || !this.draft || !this.targetReady) return null;
      const { attachmentId, options } = this.draft;
      if (this.format === 'SQL') return { attachmentId };
      if (!this.canMap || !this.targetTable || !this.mappedCount) return null;
      const mapping = Object.fromEntries(this.pairs.map((pair) => [pair.source, pair.target]));
      return { attachmentId, importSpec: { table: this.targetTable, options, mapping } };
    }
  },
  watch: {
    format(value) {
      this.$emit('show-target', value !== 'SQL');
    },
    submission(value) {
      this.$emit('ready', value);
    }
  },
  beforeUnmount() {
    this.uploading?.abort();
    this.sqlRequest?.abort();
  },
  methods: {
    async loadSql() {
      if (this.sqlRequest || !this.nextLine || !this.draft || this.format !== 'SQL') return;
      this.sqlRequest = new AbortController();
      const { signal } = this.sqlRequest;
      const data = { attachmentId: this.draft.attachmentId, startLine: this.nextLine, lineCount: 200 };
      try {
        const response = await this.$services.dmTicketPreviewSqlFile({ data, signal });
        if (signal.aborted) return;
        this.sqlFailed = !response.success;
        if (!response.success) return;
        const { content, eof } = response.data;
        this.sqlText += (this.nextLine > 1 ? '\n' : '') + content;
        this.nextLine = eof ? 0 : this.nextLine + content.split('\n').length;
      } finally {
        if (!signal.aborted) this.sqlRequest = null;
      }
    },
    removeFile() {
      this.sqlRequest?.abort();
      this.sqlRequest = null;
      this.sqlText = '';
      this.sqlFailed = false;
      this.nextLine = 1;
      this.uploading?.abort();
      this.uploading = null;
      this.appliedSheets = '';
      this.draft = null;
      this.sheets = [];
      this.pairs = [];
      this.mappingPage = 1;
      this.uploadFailed = false;
      this.file = null;
      this.format = '';
    },
    choose(file) {
      const format = file.name.split('.').pop().toUpperCase();
      if (!['SQL', 'XLSX', 'CSV', 'JSON'].includes(format) || !file.size || file.size > this.limit * 1048576) {
        this.$message.error(this.$t('imp-formats', { size: this.limit }));
        return Upload.LIST_IGNORE;
      }
      this.removeFile();
      this.format = format;
      this.file = file;
      this.upload();
      return Upload.LIST_IGNORE;
    },
    async upload() {
      if (this.uploading || !this.file) return;
      this.uploadFailed = false;
      this.uploading = new AbortController();
      const { signal } = this.uploading;
      const headers = Object.fromEntries(this.sheets.filter((s) => s.enabled).map((s) => [s.name, s.header]));
      const options = { format: this.format, sheetHeaders: headers };
      const selection = JSON.stringify(this.sheets);
      try {
        let response;
        if (this.draft && this.format === 'XLSX') {
          response = await this.$services.dmImportInspect({ data: options, params: { attachmentId: this.draft.attachmentId }, signal });
        } else {
          const data = new FormData();
          data.append('file', this.file);
          if (this.format !== 'SQL') data.append('options', new Blob([JSON.stringify(options)], { type: 'application/json' }));
          const config = { data, signal, headers: { 'Content-Type': 'multipart/form-data' } };
          response = this.format === 'SQL' ? await this.$services.dmTicketUploadSqlFile(config) : await this.$services.dmImportUpload(config);
        }
        if (signal.aborted || selection !== JSON.stringify(this.sheets) || !response.success) return;
        const draft = response.data;
        this.draft = draft;
        if (this.format === 'SQL') {
          this.loadSql();
          return;
        }
        this.mappingPage = 1;
        this.pairs = draft.report.columns.map((source) => ({ source, target: source }));
        if (!this.sheets.length) {
          this.sheets = Object.keys(draft.report.sheetRows).map((name) => ({ name, enabled: !draft.report.hiddenSheets.includes(name), header: 1 }));
        }
        this.appliedSheets = JSON.stringify(this.sheets);
      } finally {
        if (!signal.aborted) {
          this.uploading = null;
          this.uploadFailed = !this.draft;
        }
      }
    }
  }
};
</script>

<style scoped lang="less">
.import-panel {
  min-width: 0;
  flex: 1;
  overflow: auto;
  padding: 0 16px 24px 0;
  overflow-wrap: anywhere;

  &--sql {
    display: flex;
    flex-direction: column;
    min-height: 0;
    padding: 0;

    .read-only-editor-wrapper {
      flex: 1;
      min-height: 160px;
    }

    :deep(.read-only-editor) {
      height: 100% !important;
    }
  }

  @media (max-width: 767px) {
    flex: none;
    padding: 0;
    overflow: visible;

    &--sql .read-only-editor-wrapper {
      flex: none;
      height: clamp(240px, 36vh, 360px);
    }
  }
}

.import-file {
  margin-bottom: 24px;

  &.has-file {
    display: flex;
    align-items: center;
    gap: 8px;
    padding: 12px 16px;
    border-radius: 6px;
    background: var(--bg-secondary);

    :deep(.ant-upload-wrapper),
    :deep(.ant-upload) {
      display: flex;
    }
  }

  &__icon {
    font-size: 24px;
    color: var(--primary-color);
  }

  :deep(.ant-upload-drag .ant-upload-btn) {
    padding: 0;
  }

  &__choose,
  &__replace {
    color: var(--primary-color);
    cursor: pointer;
  }

  &__replace,
  &__remove {
    display: inline-flex;
    align-items: center;
    height: 32px;
    padding: 0 4px;
    font-size: 14px;
    line-height: 22px;
  }

  &__info {
    flex: 1;
    min-width: 0;
    overflow-wrap: anywhere;
  }

  &__meta,
  &__remove {
    color: var(--text-secondary);
  }

  &__meta {
    font-size: 13px;
  }

  &__drop {
    .import-file__icon {
      font-size: 36px;
    }

    padding: 32px 12px;
    background: var(--bg-secondary);
    color: var(--text-primary);
  }

  @media (max-width: 767px) {
    &.has-file {
      flex-wrap: wrap;
      padding: 12px;
    }

    &__info {
      flex-basis: 140px;
    }
  }
}
</style>
