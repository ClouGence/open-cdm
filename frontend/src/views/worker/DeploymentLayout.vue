<template>
  <div class="deployment-page">
    <AppPageTabs :model-value="activeTab" :tabs="tabs" @change="changeTab" />
    <div class="deployment-content">
      <router-view />
    </div>
  </div>
</template>

<script>
import AppPageTabs from '@/components/layout/AppPageTabs';

export default {
  name: 'DeploymentLayout',
  components: {
    AppPageTabs
  },
  computed: {
    activeTab() {
      return this.$route.meta.deploymentTab || 'control';
    },
    tabs() {
      return [
        { name: 'control', label: this.$t('machine-list.control-instances'), to: '/data-access/deployment/control' },
        { name: 'worker', label: this.$t('machine-list.worker-clusters'), to: '/data-access/deployment/worker' },
        { name: 'plugins', label: this.$t('commercial-plugin.section-title'), to: '/data-access/deployment/plugins' }
      ];
    }
  },
  methods: {
    changeTab(name) {
      const targetTab = this.tabs.find((item) => item.name === name);
      if (targetTab && targetTab.to !== this.$route.path) {
        this.$router.push(targetTab.to);
      }
    }
  }
};
</script>

<style lang="less" scoped>
.deployment-page {
  height: 100%;
  min-height: 0;
  display: flex;
  flex-direction: column;
}

.deployment-content {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
</style>
