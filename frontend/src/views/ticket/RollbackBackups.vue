<template>
  <div class="backup-management">
    <Alert v-if="!available" type="warning" show-icon>{{ $t('backup-management.unavailable') }}</Alert>
    <TableListLayout v-else>
      <template #left>
        <Input v-model="keyword" class="search" clearable :placeholder="$t('backup-management.search')" @on-enter="search" @on-clear="clearKeyword" />
        <Button type="primary" ghost @click="search">{{ $t('cha-xun') }}</Button>
      </template>
      <template #table>
        <Table size="small" :columns="columns" :locale="{ emptyText }" :data="rows" :loading="loading" :scroll="{ x: 1410 }" border>
          <template #source="{ row }">
            <router-link :to="'/ticket/' + row.ticketId">{{ row.ticketBizId }}</router-link>
          </template>
          <template #ds="{ row }">
            <div class="backup-datasource">
              <DataSourceIcon v-if="row.dataSourceType" :type="row.dataSourceType" :title="row.dataSourceType" size="20px" leftMargin="0" />
              <span class="datasource-name">{{ row.dataSourceName || '#' + row.dataSourceId }}</span>
            </div>
          </template>
          <template #status="{ row }">
            <Tag :color="statuses[row.status]">{{ $t('backup-management.' + row.status) }}</Tag>
          </template>
          <template #size="{ row }">{{ formatSize(row.fileSize) }}</template>
          <template #created="{ row }">{{ formatTime(row.gmtCreate) }}</template>
          <template #expires="{ row }">{{ formatTime(row.expireTime) }}</template>
          <template #rollback="{ row }">
            <router-link v-if="row.rollbackTicketId" :to="'/ticket/' + row.rollbackTicketId">
              {{ row.rollbackTicketBizId || '#' + row.rollbackTicketId }}
            </router-link>
            <span v-else>{{ $t('table-editor-empty-value') }}</span>
          </template>
          <template #actions="{ row }">
            <div v-if="canDownloadRollback(row)" class="table-row-actions">
              <Button type="text" size="small" :loading="previewId === row.id" @click="preview(row)">{{ $t('yu-lan') }}</Button>
              <Button type="text" size="small" @click="download(row)">{{ $t('xia-zai') }}</Button>
              <span v-if="myAuth.includes('RDP_WORKER_ORDER_REQUEST')" :title="row.canDelete ? '' : $t('backup-management.inUse')">
                <Button type="text" size="small" :disabled="!row.canDelete" :loading="deletingId === row.id" @click="confirmDelete(row)">
                  {{ $t('shan-chu') }}
                </Button>
              </span>
            </div>
            <span v-else>{{ $t('table-editor-empty-value') }}</span>
          </template>
        </Table>
      </template>
      <template #page>
        <Page
          :current="pageNum"
          :total="total"
          :page-size="pageSize"
          show-total
          show-elevator
          show-sizer
          @on-change="changePage"
          @on-page-size-change="changeSize"
        />
      </template>
    </TableListLayout>
    <ActionConfirmModal
      v-if="deleteTarget"
      deletion
      :title="$t('backup-management.deleteTitle')"
      :content="$t('backup-management.deleteConfirm', [deleteTarget.ticketBizId, deleteTarget.id])"
      :ok-text="$t('backup-management.deleteTitle')"
      @confirm="deleteBackup"
      @cancel="closeDelete"
    />
    <CCModal v-model="visible" :width="'min(1000px, 94vw)'" :title="$t('data-rollback.preview-title')">
      <template v-if="selected">
        <div class="preview-meta">
          {{ $t('backup-management.backup', [selected.ticketBizId, selected.id]) }}
        </div>
        <Alert v-if="truncated" type="warning" show-icon>{{ $t('data-rollback.preview-truncated') }}</Alert>
        <ReadOnlyEditor v-if="visible" :text="sql" :max-height="460" :ds-type="selected.dataSourceType" />
      </template>
      <template #footer>
        <Button @click="visible = false">{{ $t('guan-bi') }}</Button>
        <Button v-if="canDownloadRollback(selected)" @click="download(selected)">{{ $t('data-rollback.download-btn') }}</Button>
        <Button v-if="canCreate" type="primary" :loading="creating" @click="createTicket">{{ $t('backup-management.action') }}</Button>
      </template>
    </CCModal>
  </div>
</template>

<script>
import { mapState } from 'vuex';
import { useMediaQuery } from '@vueuse/core';
import TableListLayout from '@/layout/TableListLayout';
import ActionConfirmModal from '@/components/modal/ActionConfirmModal';
import ReadOnlyEditor from '@/components/editor/ReadOnlyEditor';
import { formatSqlFileSize } from '@/components/function/sqlFileUpload';
import dayjs from '@/utils/dayjsSetup';
import { canCreateRollbackTicket, canDownloadRollback } from './rollbackBackup';

export default {
  name: 'RollbackBackups',
  components: { TableListLayout, ReadOnlyEditor, ActionConfirmModal },
  setup() {
    return { narrow: useMediaQuery('(max-width: 720px)') };
  },
  data() {
    return {
      keyword: '',
      appliedKeyword: '',
      pageNum: 1,
      pageSize: 20,
      total: 0,
      rows: [],
      loading: false,
      failed: false,
      requestId: 0,
      previewId: null,
      selected: null,
      visible: false,
      creating: false,
      deleteTarget: null,
      deletingId: null,
      sql: '',
      truncated: false,
      statuses: { PREPARING: 'processing', CAPTURE_FAILED: 'error', COMMITTED: 'success', EXPIRED: 'default', DELETED: 'default' }
    };
  },
  computed: {
    ...mapState(['myAuth', 'dmGlobalSetting']),
    available() {
      return this.dmGlobalSetting.pluginAvailability?.['data-rollback'] === true && this.myAuth.includes('RDP_WORKER_ORDER_READ');
    },
    canCreate() {
      return canCreateRollbackTicket(this.selected, this.myAuth);
    },
    emptyText() {
      if (this.failed) return this.$t('backup-management.failed');
      if (this.appliedKeyword) return this.$t('backup-management.noResults');
      return undefined;
    },
    columns() {
      return [
        { title: this.$t('backup-management.source'), slot: 'source' },
        { title: this.$t('backup-management.linked'), slot: 'rollback' },
        { title: this.$t('shu-ju-yuan'), slot: 'ds', ellipsis: true },
        { title: this.$t('zhuang-tai'), slot: 'status', width: 128 },
        { title: this.$t('backup-management.rows'), key: 'backupRows', width: 100, align: 'right' },
        { title: this.$t('backup-management.size'), slot: 'size', width: 100, align: 'right' },
        { title: this.$t('chuang-jian-shi-jian'), slot: 'created', width: 164 },
        { title: this.$t('guo-qi-shi-jian'), slot: 'expires', width: 164 },
        { title: this.$t('cao-zuo'), slot: 'actions', fixed: this.narrow ? undefined : 'right', width: 224 }
      ];
    }
  },
  watch: {
    available: {
      immediate: true,
      handler(value) {
        if (value) this.load();
        else {
          this.requestId++;
          this.rows = [];
          this.visible = false;
          this.deleteTarget = null;
          this.previewId = null;
        }
      }
    }
  },
  methods: {
    canDownloadRollback,
    formatTime(value) {
      return value ? dayjs(value).format('YYYY-MM-DD HH:mm:ss') : '—';
    },
    formatSize(bytes) {
      return bytes ? formatSqlFileSize(bytes) : '—';
    },
    search() {
      this.appliedKeyword = this.keyword.trim();
      this.changePage(1);
    },
    clearKeyword() {
      this.keyword = '';
      this.search();
    },
    changePage(page) {
      this.pageNum = page;
      this.load();
    },
    changeSize(size) {
      this.pageSize = size;
      this.changePage(1);
    },
    async load() {
      const id = ++this.requestId;
      this.loading = true;
      this.failed = false;
      try {
        const page = { pageNum: this.pageNum, pageSize: this.pageSize };
        const res = await this.$services.dmTicketRollbackList({ data: { keyword: this.appliedKeyword, page } });
        if (id !== this.requestId) return;
        if (!res.success) throw new Error(res.message);
        this.rows = res.data.records;
        this.total = res.data.total;
      } catch {
        if (id !== this.requestId) return;
        this.rows = [];
        this.total = 0;
        this.failed = true;
      } finally {
        if (id === this.requestId) this.loading = false;
      }
    },
    async preview(row) {
      if (this.creating || !canDownloadRollback(row)) return;
      this.previewId = row.id;
      try {
        const res = await this.$services.dmTicketRollbackPreview({ data: { ticketId: row.ticketId, backupId: row.id } });
        if (this.previewId !== row.id || !res.success) return;
        this.selected = row;
        this.sql = res.data.content;
        this.truncated = res.data.truncated;
        this.visible = true;
      } finally {
        if (this.previewId === row.id) this.previewId = null;
      }
    },
    download(row) {
      if (!canDownloadRollback(row)) return;
      const base = (process.env.VUE_APP_BASE_URL || '').replace(/\/$/, '');
      const params = new URLSearchParams({ ticketId: row.ticketId, backupId: row.id });
      window.open(base + '/api/entry/approval/rollback/download?' + params, '_blank', 'noopener');
    },
    confirmDelete(row) {
      if (!row.canDelete || !canDownloadRollback(row) || !this.myAuth.includes('RDP_WORKER_ORDER_REQUEST') || this.deletingId != null) return;
      this.previewId = null;
      this.deleteTarget = row;
    },
    closeDelete() {
      this.deleteTarget = null;
    },
    async deleteBackup() {
      const row = this.deleteTarget;
      this.closeDelete();
      if (!row || this.deletingId != null || !this.available || !this.myAuth.includes('RDP_WORKER_ORDER_REQUEST')) return;
      this.deletingId = row.id;
      try {
        const data = { ticketId: row.ticketId, backupId: row.id };
        const res = await this.$services.dmTicketRollbackDelete({ data });
        if (res.success) {
          this.$Message.success(this.$t('shan-chu-cheng-gong-0'));
        }
      } finally {
        this.deletingId = null;
        if (this.available) await this.load();
      }
    },
    async createTicket() {
      if (!this.canCreate || this.creating) return;
      this.creating = true;
      try {
        const data = { ticketId: this.selected.ticketId, backupId: this.selected.id };
        const res = await this.$services.dmTicketRollbackCreateTicket({ data });
        if (res.success && res.data?.ticketId) {
          this.$Message.success(this.$t('data-rollback.create-ticket-success', [res.data.ticketId]));
          this.visible = false;
          this.load();
        }
      } finally {
        this.creating = false;
      }
    }
  }
};
</script>

<style lang="less" scoped>
.backup-management {
  height: 100%;
  min-height: 0;
  .search {
    width: 300px;
    max-width: 100%;
  }
  .backup-datasource {
    display: flex;
    align-items: center;
    gap: 6px;
  }
  .datasource-name {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }
  @media (max-width: 720px) {
    :deep(.content .option) {
      flex-wrap: wrap;
    }
    :deep(.footer) {
      overflow-x: auto;
    }
  }
}
.preview-meta {
  margin-bottom: 12px;
  overflow-wrap: anywhere;
}
</style>
