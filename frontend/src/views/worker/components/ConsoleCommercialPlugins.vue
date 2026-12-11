<template>
  <section class="page-section console-commercial-plugins">
    <div class="page-section__title">{{ $t('console-plugin.section-title') }}</div>

    <div v-if="pendingUninstallList.length" class="console-plugin-notice">
      <ul class="console-plugin-notice__list">
        <li v-for="item in pendingUninstallList" :key="item.pluginKey">
          {{ $t('console-plugin.pending-uninstall-item', [item.pluginName, item.loadedVersion || '-', item.consoleInstanceIds.join(', ')]) }}
        </li>
      </ul>
    </div>

    <div class="console-plugin-toolbar">
      <div class="console-plugin-toolbar__left">
        <Input
          v-model="searchKeyword"
          style="width: 280px"
          clearable
          :placeholder="$t('console-plugin.search-placeholder')"
          @on-enter="handleSearch"
          @on-clear="handleSearch"
        />
        <Button type="primary" ghost :disabled="loading" @click="handleSearch">
          {{ $t('cha-xun') }}
        </Button>
      </div>
      <div v-if="hasManageAuth" class="console-plugin-toolbar__right">
        <Button type="primary" @click="openUploadModal">
          {{ $t('console-plugin.upload-btn') }}
        </Button>
      </div>
    </div>

    <div class="table-container">
      <Table border stripe size="small" :columns="columns" :data="filteredPlugins" :loading="loading" :scroll="{ x: 900 }">
        <template #name="{ row }">
          <div class="plugin-name-cell">
            <img :src="cloudDmMark" class="plugin-name-cell__icon" alt="CloudDM" />
            <span class="plugin-name-cell__title">{{ row.pluginName }}</span>
          </div>
        </template>

        <template #effectiveVersions="{ row }">
          <span>{{ row.effectiveVersions.join(', ') || '—' }}</span>
        </template>

        <template #enabled="{ row }">
          <i-switch
            v-if="hasManageAuth"
            :model-value="row.enabled"
            :loading="Boolean(togglingMap[row.id])"
            :disabled="Boolean(togglingMap[row.id])"
            true-color="var(--primary-color)"
            @on-change="handleToggleEnabled(row, $event)"
          />
          <span v-else>{{ row.enabled ? $t('qi-yong') : $t('jin-yong') }}</span>
        </template>

        <template #updated="{ row }">
          <span>{{ formatDateTime(row.gmtModified) }}</span>
        </template>

        <template #actions="{ row }">
          <div class="plugin-actions">
            <a class="text-cc-primary" @click="openVersionManager(row)">
              {{ $t('console-plugin.manage-versions') }}
            </a>
            <router-link
              v-if="hasPreferenceReadAuth && row.pluginName === 'CloudDM Audit Export'"
              class="text-cc-primary"
              to="/settings/preferences?tab=sql-audit"
            >
              {{ $t('pei-zhi') }}
            </router-link>
            <a v-if="hasManageAuth" class="plugin-actions__danger" @click="openDeleteModal(row)">
              {{ $t('console-plugin.uninstall-btn') }}
            </a>
          </div>
        </template>
      </Table>
    </div>

    <CommercialPluginUploadModal v-model="showUploadModal" @refresh="$emit('refresh')" />
    <CommercialPluginVersionsModal
      v-model="showVersionsModal"
      :plugin="versionPlugin"
      :has-manage-auth="hasManageAuth"
      :refreshing="loading"
      @refresh="$emit('refresh')"
    />

    <CCModal v-model="showDeleteModal" :title="$t('console-plugin.uninstall-confirm-title')" width="460px">
      <div class="plugin-delete-confirm">
        <p>{{ $t('console-plugin.uninstall-confirm-message', [deletingPlugin?.pluginName || '']) }}</p>
      </div>
      <template #footer>
        <Button :disabled="deleting" @click="showDeleteModal = false">{{ $t('qu-xiao') }}</Button>
        <Button type="error" :loading="deleting" @click="confirmDeletePlugin">
          {{ $t('que-ren') }}
        </Button>
      </template>
    </CCModal>
  </section>
</template>

<script>
import fecha from 'fecha';
import { mapState } from 'vuex';
import cloudDmMark from '@/assets/logo-clouddm-mark.svg';
import CommercialPluginUploadModal from './CommercialPluginUploadModal';
import CommercialPluginVersionsModal from './CommercialPluginVersionsModal';

export default {
  name: 'ConsoleCommercialPlugins',
  components: {
    CommercialPluginUploadModal,
    CommercialPluginVersionsModal
  },
  props: {
    overview: {
      type: Object,
      default: null
    },
    loading: {
      type: Boolean,
      default: false
    },
    hasManageAuth: {
      type: Boolean,
      default: false
    }
  },
  emits: ['refresh'],
  data() {
    return {
      cloudDmMark,
      searchKeyword: '',
      appliedKeyword: '',
      togglingMap: {},
      showUploadModal: false,
      showVersionsModal: false,
      versionPluginId: null,
      showDeleteModal: false,
      deletingPlugin: null,
      deleting: false
    };
  },
  computed: {
    ...mapState(['myAuth']),
    hasPreferenceReadAuth() {
      return this.myAuth.includes('RDP_PRI_USER_KV_CONF_R');
    },
    plugins() {
      return this.overview?.plugins || [];
    },
    versionPlugin() {
      return this.plugins.find((plugin) => plugin.id === this.versionPluginId) || null;
    },
    pendingUninstallList() {
      return this.overview?.pendingUninstallPlugins || [];
    },
    filteredPlugins() {
      const keyword = this.appliedKeyword;
      if (!keyword) {
        return this.plugins;
      }
      return this.plugins.filter((item) => item.pluginName.toLowerCase().includes(keyword));
    },
    columns() {
      return [
        { title: this.$t('console-plugin.plugin-name'), slot: 'name', minWidth: 220 },
        { title: this.$t('console-plugin.effective-versions'), slot: 'effectiveVersions', minWidth: 150 },
        { title: this.$t('console-plugin.enabled-status'), slot: 'enabled', width: 100 },
        { title: this.$t('console-plugin.updated-at'), slot: 'updated', width: 165 },
        { title: this.$t('cao-zuo'), slot: 'actions', width: 260, fixed: 'right' }
      ];
    }
  },
  methods: {
    handleSearch() {
      this.appliedKeyword = this.searchKeyword.trim().toLowerCase();
      this.$emit('refresh');
    },
    openUploadModal() {
      this.showUploadModal = true;
    },
    openVersionManager(row) {
      this.versionPluginId = row.id;
      this.showVersionsModal = true;
    },
    openDeleteModal(row) {
      this.deletingPlugin = row;
      this.showDeleteModal = true;
    },
    async confirmDeletePlugin() {
      this.deleting = true;
      try {
        const res = await this.$services.dmConsolePluginDelete({
          params: { pluginId: this.deletingPlugin.id }
        });
        if (res.success) {
          this.$Message.success(this.$t('console-plugin.uninstall-success'));
          this.showDeleteModal = false;
          this.deletingPlugin = null;
          this.$emit('refresh');
        }
      } finally {
        this.deleting = false;
      }
    },
    async handleToggleEnabled(row, nextEnabled) {
      this.togglingMap = { ...this.togglingMap, [row.id]: true };
      try {
        const res = await this.$services.dmConsolePluginUpdateEnabled({
          data: {
            pluginId: row.id,
            enabled: nextEnabled
          }
        });
        if (res.success) {
          this.$Message.success(nextEnabled ? this.$t('console-plugin.enable-success') : this.$t('console-plugin.disable-success'));
          this.$emit('refresh');
        }
      } finally {
        const nextMap = { ...this.togglingMap };
        delete nextMap[row.id];
        this.togglingMap = nextMap;
      }
    },
    formatDateTime(val) {
      if (!val) {
        return '—';
      }
      return fecha.format(new Date(val), 'YYYY-MM-DD HH:mm:ss');
    }
  }
};
</script>

<style lang="less" scoped>
.console-commercial-plugins {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.console-plugin-notice {
  padding: 12px 16px;
  border-radius: 6px;
  background: var(--bg-secondary);
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.5;

  &__list {
    margin: 0 0 0 18px;
    padding: 0;
  }
}

.console-plugin-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;

  &__left {
    display: flex;
    align-items: center;
    flex-wrap: wrap;
    gap: 10px;
  }
}

.plugin-name-cell {
  display: flex;
  align-items: center;
  gap: 8px;

  &__icon {
    width: 18px;
    height: 18px;
    flex-shrink: 0;
    display: block;
    object-fit: contain;
  }

  &__title {
    color: var(--text-primary);
    font-weight: 500;
  }
}

[data-theme='dark'] .plugin-name-cell__icon {
  filter: brightness(0) invert(1);
}

.plugin-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 12px;

  &__danger {
    color: var(--error-color, #ff4d4f);
  }
}

.plugin-delete-confirm {
  color: var(--text-primary);
  font-size: 14px;
  line-height: 1.6;

  p {
    margin: 0;
  }
}
</style>
