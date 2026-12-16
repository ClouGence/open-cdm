<template>
  <CommercialPlugins :overview="pluginOverview" :loading="loading" :has-manage-auth="hasManageAuth" @refresh="loadOverview" />
</template>

<script>
import { mapState } from 'vuex';
import CommercialPlugins from '@/views/worker/components/CommercialPlugins';

export default {
  name: 'CommercialPluginsPage',
  components: {
    CommercialPlugins
  },
  data() {
    return {
      pluginOverview: null,
      loading: false,
      requestSeq: 0
    };
  },
  computed: {
    ...mapState(['myAuth']),
    hasManageAuth() {
      return this.myAuth.includes('DM_WORKER_MANAGE');
    }
  },
  mounted() {
    this.loadOverview();
  },
  methods: {
    async loadOverview() {
      const requestSeq = this.requestSeq + 1;
      this.requestSeq = requestSeq;
      this.loading = true;
      try {
        const res = await this.$services.dmCommercialPluginOverview();
        if (requestSeq === this.requestSeq && res.success) {
          this.pluginOverview = res.data;
        }
      } finally {
        if (requestSeq === this.requestSeq) {
          this.loading = false;
        }
      }
    }
  }
};
</script>
