<template>
  <div class="machine-list-page">
    <AppPageTabs :model-value="activeTab" :tabs="tabs" @change="changeTab" />
    <div class="machine-list-content">
      <Cluster v-if="activeTab === 'cluster'" />
      <div v-else class="console-management-scroll">
        <section class="page-section console-nodes-section">
          <div class="page-section__title">{{ $t('machine-list.control-nodes-title') }}</div>
          <div class="console-nodes-toolbar">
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
                    {{ $t('console-plugin.view-plugins') }}
                  </a>
                  <a
                    v-if="hasManageAuth"
                    class="text-cc-primary"
                    :class="{ 'is-disabled': isNodeRestartDisabled(row) }"
                    @click="openRestartModal(row)"
                  >
                    {{ $t('chong-qi') }}
                  </a>
                </div>
              </template>
            </Table>
          </div>
          <div class="console-nodes-pagination">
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
        </section>

        <ConsoleCommercialPlugins :overview="pluginOverview" :loading="consoleLoading" :has-manage-auth="hasManageAuth" @refresh="loadConsoleData" />

        <ConsolePluginDetailModal v-model="showInstancePluginModal" :instance-plugins="activeInstancePlugins" />

        <CCModal v-model="showRestartModal" :title="$t('console-plugin.restart-confirm-title')" width="460px" @on-cancel="closeRestartModal">
          <div class="console-restart-confirm">
            {{ $t('console-plugin.restart-confirm-message', [restartingTarget?.consoleInstanceId || '']) }}
          </div>
          <template #footer>
            <Button :disabled="restartingSubmitting" @click="closeRestartModal">{{ $t('qu-xiao') }}</Button>
            <Button type="primary" :loading="restartingSubmitting" @click="confirmRestartConsole">
              {{ $t('que-ren') }}
            </Button>
          </template>
        </CCModal>
      </div>
    </div>
  </div>
</template>

<script>
import { mapState } from 'vuex';
import AppPageTabs from '@/components/layout/AppPageTabs';
import Cluster from '@/views/worker/Cluster';
import ConsoleCommercialPlugins from '@/views/worker/components/ConsoleCommercialPlugins';
import ConsolePluginDetailModal from '@/views/worker/components/ConsolePluginDetailModal';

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
  name: 'MachineList',
  components: {
    AppPageTabs,
    Cluster,
    ConsoleCommercialPlugins,
    ConsolePluginDetailModal
  },
  data() {
    return {
      consoles: [],
      pluginOverview: null,
      consoleLoading: false,
      consoleRequestSeq: 0,
      consoleSearch: '',
      appliedConsoleSearch: '',
      consolePageNum: 1,
      consolePageSize: 20,
      showInstancePluginModal: false,
      activeConsoleInstanceId: '',
      showRestartModal: false,
      restartingTarget: null,
      restartingSubmitting: false,
      consoleStatusLabels,
      consoleStatusTypes
    };
  },
  computed: {
    ...mapState(['myAuth']),
    hasManageAuth() {
      return this.myAuth.includes('DM_WORKER_MANAGE');
    },
    activeTab() {
      return this.$route.query.tab === 'console' ? 'console' : 'cluster';
    },
    tabs() {
      return [
        { name: 'cluster', label: this.$t('machine-list.worker-clusters') },
        { name: 'console', label: this.$t('machine-list.control-instances') }
      ];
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
    },
    activeInstancePlugins() {
      return this.pluginOverview?.instancePlugins?.[this.activeConsoleInstanceId] || [];
    }
  },
  watch: {
    activeTab: {
      immediate: true,
      handler(tab) {
        if (tab === 'console') {
          this.loadConsoleData();
        }
      }
    }
  },
  methods: {
    changeTab(tab) {
      const query = { ...(this.$route.query || {}) };
      if (tab === 'console') {
        query.tab = 'console';
      } else {
        delete query.tab;
      }
      this.$router.replace({
        path: '/data-access/cluster',
        query
      });
    },
    handleConsoleSearch() {
      this.appliedConsoleSearch = this.consoleSearch.trim().toLowerCase();
      this.consolePageNum = 1;
      this.loadConsoleData();
    },
    handleConsolePageChange(pageNum) {
      this.consolePageNum = pageNum;
    },
    handleConsolePageSizeChange(pageSize) {
      this.consolePageSize = pageSize;
      this.consolePageNum = 1;
    },
    openInstancePluginsModal(row) {
      this.activeConsoleInstanceId = row.consoleInstanceId;
      this.showInstancePluginModal = true;
    },
    isNodeRestartDisabled(row) {
      return row.status === 'OFFLINE' || row.status === 'DRAINING';
    },
    openRestartModal(row) {
      if (this.isNodeRestartDisabled(row)) {
        return;
      }
      this.restartingTarget = row;
      this.showRestartModal = true;
    },
    closeRestartModal() {
      if (this.restartingSubmitting) {
        return;
      }
      this.showRestartModal = false;
      this.restartingTarget = null;
    },
    async confirmRestartConsole() {
      const consoleInstanceId = this.restartingTarget?.consoleInstanceId;
      if (!consoleInstanceId || this.restartingSubmitting) {
        return;
      }
      this.restartingSubmitting = true;
      try {
        const res = await this.$services.dmConsolePluginRestartNode({
          params: { consoleInstanceId }
        });
        if (res.success) {
          this.showRestartModal = false;
          this.restartingTarget = null;
          this.$Message.info(this.$t('console-plugin.restart-triggered', [consoleInstanceId]));
          this.loadConsoleData();
        }
      } finally {
        this.restartingSubmitting = false;
      }
    },
    async loadConsoleData() {
      const requestSeq = this.consoleRequestSeq + 1;
      this.consoleRequestSeq = requestSeq;
      this.consoleLoading = true;
      try {
        const [consolesRes, pluginsRes] = await Promise.all([
          this.$services.dmClusterListConsoleInstances(),
          this.$services.dmConsolePluginOverview()
        ]);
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
        if (pluginsRes.success) {
          this.pluginOverview = pluginsRes.data || null;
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
.machine-list-page {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.machine-list-content {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.machine-list-content :deep(.cluster-container.table-list-layout) {
  padding: 0;
}

.console-management-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px 24px 24px;
  display: flex;
  flex-direction: column;
  gap: 32px;
}

.console-nodes-section {
  display: flex;
  flex-direction: column;
  gap: 16px;

  .page-section__title {
    margin-bottom: 0;
  }
}

.console-management-scroll :deep(.page-section__title) {
  position: relative;
  padding-left: 11px;
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 500;
  line-height: 1.5;
}

.console-management-scroll :deep(.page-section__title::before) {
  position: absolute;
  top: 5px;
  bottom: 5px;
  left: 0;
  width: 3px;
  border-radius: 2px;
  background: var(--primary-color);
  content: '';
}

.console-nodes-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.console-nodes-pagination {
  display: flex;
  justify-content: flex-end;
}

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

.console-restart-confirm {
  color: var(--text-primary);
  font-size: 14px;
  line-height: 1.6;
}
</style>
