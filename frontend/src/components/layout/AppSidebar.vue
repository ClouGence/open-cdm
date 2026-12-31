<template>
  <aside class="app-sidebar">
    <div class="app-sidebar-brand" @click="handleGoHome">
      <AppBrandLogo />
    </div>

    <nav class="app-sidebar-nav">
      <div v-if="sidebarMenu.primary.length" class="app-sidebar-section">
        <a
          v-for="item in sidebarMenu.primary"
          :key="item.key"
          :href="item.href"
          :aria-label="item.label"
          :title="item.label"
          class="app-sidebar-item"
          :class="{ 'is-active': activeKey === item.key }"
        >
          <CustomIcon :type="item.iconName" size="16px" />
          <span>{{ item.label }}</span>
        </a>
      </div>

      <template v-if="sidebarMenu.groups.length">
        <div class="app-sidebar-divider" />
        <div class="app-sidebar-section">
          <div v-for="groupItem in sidebarMenu.groups" :key="groupItem.key" class="app-sidebar-group">
            <button
              type="button"
              class="app-sidebar-group-toggle"
              :class="{ 'is-expanded': isGroupExpanded(groupItem.key) }"
              :aria-label="groupItem.label"
              :title="groupItem.label"
              @click="toggleGroup(groupItem.key)"
            >
              <CustomIcon :type="groupItem.iconName" size="16px" />
              <span class="app-sidebar-group-toggle__label">{{ groupItem.label }}</span>
              <span class="app-sidebar-group-toggle__chevron" :class="{ 'is-expanded': isGroupExpanded(groupItem.key) }" />
            </button>
            <div v-show="isGroupExpanded(groupItem.key)" class="app-sidebar-group-body">
              <a
                v-for="child in groupItem.children"
                :key="child.key"
                :href="child.href"
                :aria-label="child.label"
                :title="child.label"
                class="app-sidebar-item app-sidebar-item--depth-1"
                :class="{ 'is-active': activeKey === child.key }"
              >
                <span>{{ child.label }}</span>
              </a>
            </div>
          </div>
        </div>
      </template>
      <button v-if="aiCapabilitiesError" type="button" class="app-sidebar-item" @click="$store.dispatch('loadAiCapabilities')">
        {{ $t('ai.retryCapabilities') }}
      </button>
    </nav>

    <footer v-if="displaySidebarVersion" class="app-sidebar-footer">
      <span class="app-sidebar-version-chip">{{ displaySidebarVersion }}</span>
    </footer>
  </aside>
</template>

<script>
import appLogger from '@/utils/logger';
import { mapGetters, mapState } from 'vuex';
import AppBrandLogo from '@/components/layout/AppBrandLogo';
import { findSidebarParentKeys } from '@/utils/buildSidebarMenu';
import { saveLastWorkbenchRoute } from '@/utils/workbenchRoute';
import { resolveDisplayVersion } from '@/utils/version';

export default {
  name: 'AppSidebar',
  components: { AppBrandLogo },
  emits: ['check-version'],
  data() {
    return {
      expandedGroups: {},
      sidebarVersion: ''
    };
  },
  computed: {
    ...mapGetters(['isDesktop']),
    ...mapState(['myCatLog', 'userInfo', 'sidebarMenu', 'defaultRedirectUrl', 'dmGlobalSetting', 'aiCapabilitiesError']),
    displaySidebarVersion() {
      return this.sidebarVersion || resolveDisplayVersion(this.dmGlobalSetting);
    },
    activeKey() {
      const path = this.$route.path;
      if (path.indexOf('/sql') > -1) {
        return 'sql';
      }
      if (path === '/cicd' || path === '/cicd/') {
        return 'cicd';
      }
      if (path.indexOf('/cicd') > -1) {
        return 'cicd';
      }
      if (path === '/ticket' || path === '/ticket/') {
        return 'ticket';
      }
      if (path.indexOf('/ticket') > -1) {
        return 'ticket';
      }
      if (path.indexOf('/datasource') === 0) {
        return '/datasource';
      }
      if (path === '/env' || path.indexOf('/env/') === 0 || path.indexOf('/system/env') > -1) {
        return '/env';
      }
      if (path.indexOf('/data-access/deployment') === 0 || path.indexOf('/data-access/cluster') === 0 || path.indexOf('/system/dmmachine') > -1) {
        return '/data-access/deployment';
      }
      if (path === '/data-access/backups' || path === '/data-access/backups/') {
        return '/data-access/backups';
      }
      if (path.indexOf('/data-access/rules') === 0 || path.indexOf('/system/dmrule') > -1) {
        return '/data-access/rules';
      }
      if (path.indexOf('/integrations/im') === 0 || path.indexOf('/system/im') > -1) {
        return '/integrations/im';
      }
      if (path.indexOf('/integrations/git') === 0 || path.indexOf('/system/devops') > -1) {
        return '/integrations/git';
      }
      if (path.indexOf('/integrations/sso') === 0 || path.indexOf('/system/sso') > -1) {
        return '/integrations/sso';
      }
      if (path.indexOf('/settings/profile') === 0 || path.indexOf('/system/profile') > -1) {
        return '/settings/profile';
      }
      if (path.indexOf('/settings/ai') === 0) return '/settings/ai';
      if (path.indexOf('/settings/preferences') === 0 || path.indexOf('/system/preference') > -1) {
        return '/settings/preferences';
      }
      if (path.indexOf('/system/permission') > -1) {
        return this.$route.query.type === 'apply' ? '/system/permission/apply' : '/system/permission';
      }
      if (path.indexOf('/manager/role') === 0 || path.indexOf('/system/role') > -1) {
        return '/manager/role';
      }
      if (path.indexOf('/manager/account') === 0 || path.indexOf('/system/account') > -1) {
        return '/manager/account';
      }
      if (path.indexOf('/manager/logs') === 0 || path.indexOf('/system/operation_log') > -1 || path.indexOf('/system/sql_log') > -1) {
        return '/manager/logs';
      }
      if (path.indexOf('/system/management/accounts/role') > -1) {
        return '/manager/role';
      }
      if (path.indexOf('/system/management/accounts') > -1 || path.indexOf('/system/account') > -1) {
        return '/manager/account';
      }
      if (path.indexOf('/system/management/logs') > -1 || path.indexOf('/system/operation_log') > -1 || path.indexOf('/system/sql_log') > -1) {
        return '/manager/logs';
      }
      if (path.indexOf('/system/profile') > -1) {
        return '/settings/profile';
      }
      if (path.indexOf('/system') > -1) {
        const parts = path.split('/').filter(Boolean);
        if (parts.length >= 2) {
          return `/${parts[0]}/${parts[1]}`;
        }
      }
      return '';
    }
  },
  watch: {
    activeKey: {
      handler() {
        this.syncExpandedGroups();
      },
      immediate: true
    },
    sidebarMenu: {
      handler() {
        this.syncExpandedGroups();
      },
      deep: true
    }
  },
  mounted() {
    this.loadSidebarVersion();
  },
  methods: {
    async loadSidebarVersion() {
      const cachedVersion = resolveDisplayVersion(this.dmGlobalSetting);
      if (cachedVersion) {
        this.sidebarVersion = cachedVersion;
        return;
      }

      try {
        const res = await this.$services.dmGlobalSettings();
        if (res.success && res.data?.version) {
          this.sidebarVersion = resolveDisplayVersion(res.data);
        }
      } catch (error) {
        appLogger.error(error);
      }
    },
    handleGoHome() {
      if (this.myCatLog.includes('CAT_DM_CONSOLE')) {
        saveLastWorkbenchRoute(this.$route, this.userInfo?.uid);
        this.$router.push({ path: '/sql' }).catch(() => {});
        return;
      }

      const fallback = this.defaultRedirectUrl || '/cicd';
      if (this.$route.path !== fallback) {
        this.$router.push({ path: fallback }).catch(() => {});
      }
    },
    isGroupExpanded(key) {
      return !!this.expandedGroups[key];
    },
    toggleGroup(key) {
      this.expandedGroups = {
        ...this.expandedGroups,
        [key]: !this.isGroupExpanded(key)
      };
    },
    syncExpandedGroups() {
      if (!this.sidebarMenu || !this.activeKey) {
        return;
      }
      const parentKeys = findSidebarParentKeys(this.sidebarMenu, this.activeKey);
      if (!parentKeys.length) {
        return;
      }
      const next = { ...this.expandedGroups };
      parentKeys.forEach((key) => {
        next[key] = true;
      });
      this.expandedGroups = next;
    }
  }
};
</script>
