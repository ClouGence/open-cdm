<template>
  <CCModal
    :model-value="modelValue"
    :title="$t('console-plugin.instance-detail-title')"
    width="680px"
    @update:modelValue="$emit('update:modelValue', $event)"
    @on-cancel="$emit('update:modelValue', false)"
  >
    <Table border stripe size="small" :columns="instanceColumns" :data="instancePlugins" :scroll="{ x: 600 }">
      <template #pluginName="{ row }">
        <div class="plugin-detail-name">
          <img :src="cloudDmMark" class="plugin-detail-name__icon" alt="CloudDM" />
          <span>{{ row.pluginName }}</span>
          <span v-if="row.uninstalled" class="plugin-detail-tag">{{ $t('console-plugin.uninstalled-tag') }}</span>
        </div>
      </template>
      <template #loadedVersion="{ row }">
        <span>{{ row.loadedVersion || '—' }}</span>
      </template>
      <template #targetVersion="{ row }">
        <span>{{ row.targetVersion || '—' }}</span>
      </template>
      <template #effectiveStatus="{ row }">
        <cc-status
          :type="effectiveStatusType(row.effectiveStatus)"
          :color="effectiveStatusColor(row.effectiveStatus)"
          :content="effectiveStatusLabel(row.effectiveStatus)"
        />
      </template>
    </Table>

    <template #footer>
      <Button @click="$emit('update:modelValue', false)">{{ $t('guan-bi') }}</Button>
    </template>
  </CCModal>
</template>

<script>
import cloudDmMark from '@/assets/logo-clouddm-mark.svg';

export default {
  name: 'ConsolePluginDetailModal',
  props: {
    modelValue: {
      type: Boolean,
      required: true
    },
    instancePlugins: {
      type: Array,
      required: true
    }
  },
  emits: ['update:modelValue'],
  data() {
    return { cloudDmMark };
  },
  computed: {
    instanceColumns() {
      return [
        { title: this.$t('console-plugin.plugin-name'), slot: 'pluginName', minWidth: 220 },
        { title: this.$t('console-plugin.loaded-version'), slot: 'loadedVersion', width: 120 },
        { title: this.$t('console-plugin.enabled-version'), slot: 'targetVersion', width: 120 },
        { title: this.$t('console-plugin.effective-status'), slot: 'effectiveStatus', width: 140 }
      ];
    }
  },
  methods: {
    effectiveStatusType(status) {
      if (status === 'EFFECTIVE') return 'success';
      if (status === 'LOAD_FAILED') return 'error';
      return 'warning';
    },
    effectiveStatusColor(status) {
      if (status === 'DISABLED' || status === 'OFFLINE') {
        return 'var(--text-tertiary)';
      }
      return '';
    },
    effectiveStatusLabel(status) {
      const map = {
        EFFECTIVE: 'console-plugin.status-effective',
        PENDING_RESTART: 'console-plugin.status-pending-restart',
        LOAD_FAILED: 'console-plugin.status-load-failed',
        DISABLED: 'console-plugin.status-disabled',
        OFFLINE: 'li-xian'
      };
      return this.$t(map[status] || 'console-plugin.status-pending-restart');
    }
  }
};
</script>

<style lang="less" scoped>
.plugin-detail-name {
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--text-primary);
  font-weight: 500;

  &__icon {
    width: 16px;
    height: 16px;
    flex-shrink: 0;
    display: block;
    object-fit: contain;
  }
}

[data-theme='dark'] .plugin-detail-name__icon {
  filter: brightness(0) invert(1);
}

.plugin-detail-tag {
  padding: 1px 6px;
  border-radius: 4px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 12px;
  font-weight: 400;
}
</style>
