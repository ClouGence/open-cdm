<template>
  <div>
    <CCModal v-model="visible" :title="title" width="1080px">
      <Table border stripe size="small" :columns="columns" :data="rows" :loading="loading">
        <template #name="{ row }">
          {{ filter.pluginId ? row.node.name : row.pluginName }}
          <span v-if="row.uninstalled">({{ $t('commercial-plugin.uninstalled-tag') }})</span>
        </template>
        <template #role="{ row }">{{ $t('commercial-plugin.runtime-' + row.node.instanceType) }}</template>
        <template #status="{ row }">
          <cc-status
            :type="statusType(row.effectiveStatus)"
            :color="statusColor(row.effectiveStatus)"
            :content="$t(statusLabel(row.effectiveStatus))"
          />
          <div v-if="row.errorMessage" class="plugin-error">{{ row.errorMessage }}</div>
        </template>
        <template #actions="{ row }">
          <div class="plugin-actions" v-if="row.node.online">
            <Button v-if="needsRestart(row)" type="text" size="small" :disabled="submitting" @click="askRestart(row.node)">
              {{ $t('commercial-plugin.restart') }}
            </Button>
          </div>
        </template>
      </Table>
      <template #footer>
        <Button v-if="canManageNode && rows.some(needsRestart)" :disabled="loading || submitting" @click="askRestart(selectedNode)">
          {{ $t('commercial-plugin.restart') }}
        </Button>
        <Button :loading="loading" :disabled="submitting" @click="refresh">{{ $t('shua-xin') }}</Button>
        <Button @click="visible = false">{{ $t('guan-bi') }}</Button>
      </template>
    </CCModal>
    <CCModal v-model="confirmVisible" :title="$t('commercial-plugin.restart')" width="460px">
      {{ restartMessage }}
      <template #footer>
        <Button :disabled="submitting" @click="confirmVisible = false">{{ $t('qu-xiao') }}</Button>
        <Button type="primary" :loading="submitting" @click="restart">{{ $t('que-ren') }}</Button>
      </template>
    </CCModal>
  </div>
</template>

<script>
import { mapState } from 'vuex';

const STATUS_LABELS = {
  EFFECTIVE: 'commercial-plugin.status-effective',
  PENDING_RESTART: 'commercial-plugin.status-pending-restart',
  LOAD_FAILED: 'commercial-plugin.status-load-failed',
  DISABLED: 'commercial-plugin.status-disabled',
  INCOMPATIBLE: 'commercial-plugin.status-incompatible',
  PENDING_UNINSTALL: 'commercial-plugin.status-pending-uninstall',
  OFFLINE: 'li-xian'
};

export default {
  name: 'CommercialPluginDetailModal',
  emits: ['refresh'],
  data() {
    return {
      visible: false,
      loading: false,
      submitting: false,
      confirmVisible: false,
      target: null,
      filter: {},
      overview: null
    };
  },
  computed: {
    ...mapState(['myAuth']),
    title() {
      const label = this.filter.pluginId ? 'commercial-plugin.instance-detail-title' : 'commercial-plugin.view-plugins';
      return [this.$t(label), this.filter.name || this.filter.consoleId || this.selectedNode?.name].filter(Boolean).join(' · ');
    },
    restartMessage() {
      if (this.overview?.embedded) return this.$t('commercial-plugin.restart-alone');
      const key = this.target?.workerId ? 'commercial-plugin.restart-worker' : 'commercial-plugin.restart-confirm-message';
      return this.$t(key, [this.target?.name || '']);
    },
    selectedNode() {
      const { consoleId, workerId } = this.filter;
      if (!consoleId && !workerId) return null;
      return this.overview?.instances.find((node) =>
        consoleId ? node.instanceType === 'CONSOLE' && node.instanceId === consoleId : node.workerId === workerId
      );
    },
    canManageNode() {
      return this.selectedNode?.online && this.myAuth.includes('DM_WORKER_MANAGE');
    },
    rows() {
      const rows = [];
      for (const node of this.overview?.instances || []) {
        if (!this.filter.pluginId && node !== this.selectedNode) continue;
        for (const plugin of node.plugins) {
          if (this.filter.pluginId && this.filter.pluginId !== plugin.pluginId) continue;
          rows.push({ ...plugin, node });
        }
      }
      return rows;
    },
    columns() {
      const columns = [
        { title: this.$t(this.filter.pluginId ? 'commercial-plugin.node' : 'commercial-plugin.plugin-name'), slot: 'name', minWidth: 160 },
        { title: this.$t('commercial-plugin.node-type'), slot: 'role', width: 105 },
        { title: this.$t('commercial-plugin.target'), key: 'targetVersion', width: 110 },
        { title: this.$t('commercial-plugin.loaded-version'), key: 'loadedVersion', width: 120 },
        { title: this.$t('commercial-plugin.effective-status'), slot: 'status', minWidth: 150 }
      ];
      if (this.filter.pluginId && this.myAuth.includes('DM_WORKER_MANAGE')) {
        columns.push({ title: this.$t('cao-zuo'), slot: 'actions', width: 130 });
      }
      return columns;
    }
  },
  methods: {
    needsRestart(row) {
      return ['PENDING_RESTART', 'PENDING_UNINSTALL', 'LOAD_FAILED'].includes(row.effectiveStatus);
    },
    statusLabel(status) {
      return STATUS_LABELS[status];
    },
    statusType(status) {
      if (status === 'EFFECTIVE') return 'success';
      if (['LOAD_FAILED', 'INCOMPATIBLE'].includes(status)) return 'error';
      return 'warning';
    },
    statusColor(status) {
      return status === 'DISABLED' || status === 'OFFLINE' ? 'var(--text-tertiary)' : '';
    },
    async open(filter, action = 'view') {
      if (this.loading || this.submitting) return;
      this.filter = filter;
      this.overview = null;
      this.visible = action === 'view';
      await this.fetchOverview();
      if (action === 'view' || !this.overview) return;
      const node = this.selectedNode;
      if (!node?.online) {
        this.$Message.warning(this.$t('commercial-plugin.unavailable'));
        return;
      }
      if (action === 'restart') {
        this.askRestart(node);
      }
    },
    async fetchOverview() {
      this.loading = true;
      try {
        const res = await this.$services.dmCommercialPluginOverview();
        if (res.success) {
          this.overview = res.data;
        }
      } finally {
        this.loading = false;
      }
    },
    async refresh() {
      if (this.loading) return;
      await this.fetchOverview();
      this.$emit('refresh');
    },
    askRestart(node) {
      this.target = node;
      this.confirmVisible = true;
    },
    async restart() {
      this.submitting = true;
      try {
        const node = this.target;
        const res = node.workerId
          ? await this.$services.dmCommercialPluginRestartWorker({ params: { workerId: node.workerId } })
          : await this.$services.dmCommercialPluginRestartNode({ params: { consoleInstanceId: node.instanceId } });
        if (res.success) {
          this.confirmVisible = false;
          this.$Message.info(this.$t('commercial-plugin.restarting'));
          if (this.visible) await this.fetchOverview();
          this.$emit('refresh');
        }
      } finally {
        this.submitting = false;
      }
    }
  }
};
</script>

<style lang="less" scoped>
.plugin-error {
  color: var(--text-secondary);
  overflow-wrap: anywhere;
}
.plugin-actions {
  display: flex;
  flex-wrap: wrap;
}
</style>
