<template>
  <div class="table-list-layout">
    <div class="table-list">
      <div class="content">
        <div class="option">
          <div class="left">
            <Input
              v-model="consoleSearch"
              style="width: 280px"
              clearable
              :placeholder="$t('machine-list.search-console-placeholder')"
              @on-enter="handleConsoleSearch"
              @on-clear="handleConsoleSearch"
            />
            <Button type="primary" ghost :disabled="consoleLoading" @click="handleConsoleSearch">
              {{ $t('cha-xun') }}
            </Button>
          </div>
        </div>
        <div class="table-container">
          <Table border stripe :columns="consoleColumns" :data="pagedConsoles" :scroll="{ x: 760 }" size="small" :loading="consoleLoading">
            <template #address="{ row }">{{ row.advertiseUrl || '—' }}</template>
            <template #status="{ row }">
              <div class="console-status">
                <cc-status :type="consoleStatusTypes[row.status] || 'error'" :content="$t(consoleStatusLabels[row.status] || 'li-xian')" />
              </div>
            </template>
            <template #actions="{ row }">
              <div class="console-node-actions">
                <a class="text-cc-primary" @click="openInstancePluginsModal(row)">
                  {{ $t('commercial-plugin.view-plugins') }}
                </a>
                <a v-if="hasManageAuth" class="text-cc-primary" :class="{ 'is-disabled': isNodeRestartDisabled(row) }" @click="openRestartModal(row)">
                  {{ $t('chong-qi') }}
                </a>
              </div>
            </template>
          </Table>
        </div>
      </div>
    </div>
    <div class="page-footer-container">
      <div class="page-footer-paging">
        <Page
          :total="filteredConsoles.length"
          show-total
          show-elevator
          show-sizer
          v-model="consolePageNum"
          :page-size="consolePageSize"
          @on-change="handleConsolePageChange"
          @on-page-size-change="handleConsolePageSizeChange"
        />
      </div>
    </div>

    <CommercialPluginDetailModal ref="details" @refresh="loadConsoles" />
  </div>
</template>

<script>
import { mapState } from 'vuex';
import CommercialPluginDetailModal from '@/views/worker/components/CommercialPluginDetailModal';

const consoleStatusLabels = {
  STARTING: 'machine-list.starting',
  READY: 'machine-list.ready',
  DRAINING: 'machine-list.draining',
  OFFLINE: 'li-xian'
};

const consoleStatusTypes = {
  STARTING: 'warning',
  READY: 'success',
  DRAINING: 'warning',
  OFFLINE: 'error'
};

export default {
  name: 'ControlCluster',
  components: {
    CommercialPluginDetailModal
  },
  data() {
    return {
      consoles: [],
      consoleLoading: false,
      consoleRequestSeq: 0,
      consoleSearch: '',
      appliedConsoleSearch: '',
      consolePageNum: 1,
      consolePageSize: 20,
      consoleStatusLabels,
      consoleStatusTypes
    };
  },
  computed: {
    ...mapState(['myAuth']),
    hasManageAuth() {
      return this.myAuth.includes('DM_WORKER_MANAGE');
    },
    consoleColumns() {
      return [
        { title: this.$t('shi-li-id'), key: 'consoleInstanceId', minWidth: 160, tooltip: true },
        { title: this.$t('machine-list.advertised-address'), slot: 'address', minWidth: 200 },
        { title: this.$t('zhuang-tai'), slot: 'status', width: 130 },
        { title: this.$t('cao-zuo'), slot: 'actions', width: this.hasManageAuth ? 160 : 110, fixed: 'right' }
      ];
    },
    filteredConsoles() {
      const keyword = this.appliedConsoleSearch;
      if (!keyword) {
        return this.consoles;
      }
      return this.consoles.filter((item) => {
        const id = item.consoleInstanceId.toLowerCase();
        const address = String(item.advertiseUrl || '').toLowerCase();
        return id.includes(keyword) || address.includes(keyword);
      });
    },
    pagedConsoles() {
      const start = (this.consolePageNum - 1) * this.consolePageSize;
      return this.filteredConsoles.slice(start, start + this.consolePageSize);
    }
  },
  mounted() {
    this.loadConsoles();
  },
  methods: {
    handleConsoleSearch() {
      this.appliedConsoleSearch = this.consoleSearch.trim().toLowerCase();
      this.consolePageNum = 1;
      this.loadConsoles();
    },
    handleConsolePageChange(pageNum) {
      this.consolePageNum = pageNum;
    },
    handleConsolePageSizeChange(pageSize) {
      this.consolePageSize = pageSize;
      this.consolePageNum = 1;
    },
    openInstancePluginsModal(row) {
      this.$refs.details.open({ consoleId: row.consoleInstanceId });
    },
    isNodeRestartDisabled(row) {
      return row.status === 'OFFLINE' || row.status === 'DRAINING';
    },
    openRestartModal(row) {
      if (this.isNodeRestartDisabled(row)) {
        return;
      }
      this.$refs.details.open({ consoleId: row.consoleInstanceId }, 'restart');
    },
    async loadConsoles() {
      const requestSeq = this.consoleRequestSeq + 1;
      this.consoleRequestSeq = requestSeq;
      this.consoleLoading = true;
      try {
        const consolesRes = await this.$services.dmClusterListConsoleInstances();
        if (requestSeq !== this.consoleRequestSeq) {
          return;
        }
        if (consolesRes.success) {
          this.consoles = consolesRes.data || [];
          const maxPage = Math.max(1, Math.ceil(this.filteredConsoles.length / this.consolePageSize));
          if (this.consolePageNum > maxPage) {
            this.consolePageNum = maxPage;
          }
        }
      } finally {
        if (requestSeq === this.consoleRequestSeq) {
          this.consoleLoading = false;
        }
      }
    }
  }
};
</script>

<style lang="less" scoped>
.console-status {
  display: inline-flex;
  align-items: center;
}

.console-node-actions {
  display: flex;
  align-items: center;
  gap: 12px;

  a.is-disabled {
    color: var(--text-tertiary);
    cursor: not-allowed;
    pointer-events: none;
  }
}
</style>
