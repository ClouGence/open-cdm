<template>
  <CCModal
    :model-value="modelValue && !!plugin"
    :title="$t('commercial-plugin.manage-versions')"
    width="640px"
    @update:modelValue="handleVisibility"
    @on-cancel="handleVisibility(false)"
  >
    <Table size="small" :columns="columns" :data="versions" :loading="loadingVersions" :scroll="{ x: 520 }">
      <template #enabled="{ row }">
        <i-switch
          v-if="hasManageAuth"
          :model-value="row.id === plugin?.activeVersionId"
          :loading="savingVersionId === row.id"
          :disabled="savingVersionId !== null || refreshing"
          true-color="var(--primary-color)"
          @on-change="setVersionEnabled(row.id, $event)"
        />
        <span v-else>{{ row.id === plugin?.activeVersionId ? $t('yi-qi-yong') : $t('commercial-plugin.version-disabled') }}</span>
      </template>
    </Table>
    <template #footer>
      <Button :disabled="savingVersionId !== null" @click="handleVisibility(false)">{{ $t('guan-bi') }}</Button>
    </template>
  </CCModal>
</template>

<script>
export default {
  name: 'CommercialPluginVersionsModal',
  props: {
    modelValue: {
      type: Boolean,
      required: true
    },
    plugin: {
      type: Object,
      default: null
    },
    hasManageAuth: {
      type: Boolean,
      default: false
    },
    refreshing: {
      type: Boolean,
      default: false
    }
  },
  emits: ['update:modelValue', 'refresh'],
  data() {
    return {
      versions: [],
      loadingVersions: false,
      versionsRequest: 0,
      savingVersionId: null
    };
  },
  computed: {
    columns() {
      return [
        { title: this.$t('ban-ben'), key: 'version', minWidth: 100, tooltip: true },
        { title: this.$t('commercial-plugin.sdk-version'), key: 'sdkVersion', width: 115, tooltip: true },
        { title: this.$t('commercial-plugin.package-file'), key: 'fileName', minWidth: 145, tooltip: true },
        { title: this.$t('commercial-plugin.enabled-status'), slot: 'enabled', width: 110 }
      ];
    }
  },
  watch: {
    modelValue(visible) {
      this.versionsRequest += 1;
      if (visible && this.plugin) {
        this.versions = [];
        this.loadVersions(this.plugin.id);
      }
    },
    plugin(value, previous) {
      if (!value && previous && this.modelValue) {
        this.handleVisibility(false);
      }
    }
  },
  methods: {
    async loadVersions(pluginId) {
      const request = this.versionsRequest;
      this.loadingVersions = true;
      try {
        const res = await this.$services.dmCommercialPluginListVersions({ params: { pluginId } });
        if (request === this.versionsRequest && res.success) {
          this.versions = res.data;
        }
      } finally {
        if (request === this.versionsRequest) {
          this.loadingVersions = false;
        }
      }
    },
    handleVisibility(visible) {
      if (this.savingVersionId === null) {
        this.$emit('update:modelValue', visible);
      }
    },
    async setVersionEnabled(id, enabled) {
      const versionId = enabled ? id : null;
      this.savingVersionId = id;
      try {
        const res = await this.$services.dmCommercialPluginSetActiveVersion({
          data: { pluginId: this.plugin.id, versionId }
        });
        if (res.success) {
          this.$Message.success(this.$t('commercial-plugin.version-change-saved'));
        }
      } finally {
        this.$emit('refresh');
        this.savingVersionId = null;
      }
    }
  }
};
</script>
