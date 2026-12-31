<template>
  <div class="ticket-ds-select" data-native-scrollbar>
    <div class="ticket-ds-select__field">
      <span class="ticket-ds-select__label">
        <span v-if="required" class="ticket-ds-select__required">*</span>
        {{ $t('shi-li-1') }}
      </span>
      <div class="ticket-ds-select__instance" :class="{ 'is-error': error }">
        <CustomIcon v-if="selectedInstance" :type="selectedInstance.objAttr.dsType" rightMargin />
        <Select
          class="ticket-ds-select__control"
          v-model="ticketData.instanceId"
          @on-change="handleChangeInstance"
          :placeholder="$t('qing-xuan-ze-shu-ju-yuan-shi-li')"
          filterable
        >
          <OptionGroup v-for="group in groupedDsList" :key="group.envId" :label="group.envName">
            <Option v-for="ds in group.dsList" :value="ds.objId" :key="ds.objId" :label="ds.objName">
              <div class="ticket-ds-select__option">
                <CustomIcon :type="ds.objAttr.dsType" rightMargin />
                {{ ds.objName }}
              </div>
            </Option>
          </OptionGroup>
          <Option v-for="ds in ungroupedDsList" :value="ds.objId" :key="ds.objId" :label="ds.objName">
            <div class="ticket-ds-select__option">
              <CustomIcon :type="ds.objAttr.dsType" rightMargin />
              {{ ds.objName }}
            </div>
          </Option>
        </Select>
      </div>
    </div>
    <div v-if="ticketData.showCatalogSelect" class="ticket-ds-select__field">
      <span class="ticket-ds-select__label">
        {{ $t(usesCatalog ? 'ticket-catalog' : 'shu-ju-ku') }}
        <button type="button" :title="$t('shua-xin-huan-cun')" :aria-label="$t('shua-xin-huan-cun')" @click="handleRefreshCacheCatalog">
          <CustomIcon type="icon-v2-Refresh" />
        </button>
      </span>
      <Select
        v-model="ticketData.catalog"
        :placeholder="$t(usesCatalog ? 'ticket-select-catalog' : 'qing-xuan-ze-shu-ju-ku')"
        filterable
        @on-change="handleCatalogChange(true)"
      >
        <Option v-for="catalog in selectedDs.CATALOG_LIST" :value="catalog.objName" :key="catalog.objName" :label="catalog.objName">
          {{ catalog.objName }}
        </Option>
      </Select>
    </div>
    <div v-if="ticketData.showSchemaSelect" class="ticket-ds-select__field">
      <span class="ticket-ds-select__label">
        {{ $t(isSchema ? 'schema-quan-xian' : 'shu-ju-ku') }}
        <button type="button" :title="$t('shua-xin-huan-cun')" :aria-label="$t('shua-xin-huan-cun')" @click="handleRefreshCacheSchema">
          <CustomIcon type="icon-v2-Refresh" />
        </button>
      </span>
      <Select v-model="ticketData.schema" :placeholder="$t(isSchema ? 'ticket-select-schema' : 'qing-xuan-ze-shu-ju-ku')" filterable>
        <Option v-for="schema in selectedDs.SCHEMA_LIST" :value="schema.objName" :key="schema.objName" :label="schema.objName">
          {{ schema.objName }}
        </Option>
      </Select>
    </div>
    <div v-if="showTable" class="ticket-ds-select__field ticket-ds-select__table">
      <span class="ticket-ds-select__label">
        {{ $t('biao') }}
        <button
          v-if="ticketData.schema"
          type="button"
          :title="$t('shua-xin-huan-cun')"
          :aria-label="$t('shua-xin-huan-cun')"
          @click="$emit('refresh-tables')"
        >
          <CustomIcon type="icon-v2-Refresh" />
        </button>
      </span>
      <Select
        v-model="ticketData.importTable"
        :disabled="!ticketData.schema || tablesLoading"
        :placeholder="$t('qing-xuan-ze-mu-biao-biao')"
        filterable
        clearable
      >
        <Option v-for="table in tables" :key="table" :value="table" :label="table">{{ table }}</Option>
      </Select>
    </div>

    <div v-if="!ticketData.ticketEnable" style="line-height: 32px; color: red">
      {{ $t('huan-jing-mei-you-qi-yong-gong-dan') }}
    </div>
  </div>
</template>

<script>
export default {
  props: {
    ds: Object,
    ticketData: Object,
    allDsList: Array,
    allEnvList: Array,
    handleChangeInstance: Function,
    handleCatalogChange: Function,
    selectedDs: Object,
    required: Boolean,
    error: Boolean,
    showTable: Boolean,
    tables: Array,
    tablesLoading: Boolean
  },
  data() {
    return {
      lastSchemaValue: '',
      lastCatalogValue: ''
    };
  },
  watch: {
    'ticketData.schema': function (newVal, oldVal) {
      this.lastSchemaValue = newVal;
    },
    'ticketData.catalog': function (newVal, oldVal) {
      this.lastCatalogValue = newVal;
    }
  },
  computed: {
    usesCatalog() {
      return ['Doris', 'SelectDB', 'StarRocks'].includes(this.ticketData.dataSourceType);
    },
    isSchema() {
      if (this.usesCatalog) return false;
      if (this.ticketData.showCatalogSelect) return true;
      return ['Oracle', 'ObForOracle', 'GoldenDBOracle', 'KingbaseESOracle', 'YashanDBOracle'].includes(this.ticketData.dataSourceType);
    },
    groupedDsList() {
      const dsListByEnvId = new Map();
      this.allDsList.forEach((ds) => {
        const envId = String(ds.objAttr.dsEnvId);
        if (!dsListByEnvId.has(envId)) {
          dsListByEnvId.set(envId, []);
        }
        dsListByEnvId.get(envId).push(ds);
      });

      return this.allEnvList
        .map((env) => ({
          envId: String(env.id),
          envName: env.envName,
          dsList: dsListByEnvId.get(String(env.id)) || []
        }))
        .filter((group) => group.dsList.length > 0);
    },
    ungroupedDsList() {
      const envIds = new Set(this.allEnvList.map((env) => String(env.id)));
      return this.allDsList.filter((ds) => !envIds.has(String(ds.objAttr.dsEnvId)));
    },
    selectedInstance() {
      return this.allDsList.find((ds) => ds.objId === this.ticketData.instanceId);
    }
  },
  methods: {
    handleRefreshCacheCatalog() {
      this.$emit('restore-catalog', this.lastCatalogValue);
    },
    handleRefreshCacheSchema() {
      this.$emit('restore-schema', this.lastSchemaValue);
    }
  }
};
</script>

<style lang="less" scoped>
.ticket-ds-select {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 12px;
}

// Keep the scrollbar inside the dropdown so it follows the menu's scale and opacity.
.ticket-ds-select[data-native-scrollbar] :deep(.ivu-select-dropdown-list) {
  scrollbar-width: auto;

  &::-webkit-scrollbar {
    display: block;
    width: 10px;
    height: 10px;
  }

  &::-webkit-scrollbar-thumb {
    border: 2px solid transparent;
    border-radius: 999px;
    background-clip: padding-box;
    background-color: color-mix(in srgb, var(--text-primary) 24%, transparent);

    &:hover {
      background-color: color-mix(in srgb, var(--text-primary) 40%, transparent);
    }
  }
}

.ticket-ds-select__field {
  flex: 1 1 160px;
  min-width: 0;
  max-width: 240px;
}

.ticket-ds-select__label {
  display: flex;
  align-items: center;
  gap: 4px;
  height: 20px;
  margin-bottom: 8px;
  font-size: 14px;
  color: var(--text-primary);

  button {
    display: inline-flex;
    align-items: center;
    border: 0;
    background: transparent;
    padding: 2px;
    cursor: pointer;
    color: var(--text-secondary);
  }
}

.ticket-ds-select__required {
  color: #f5222d;
}

.ticket-ds-select__instance {
  display: flex;
  align-items: center;
  min-width: 0;

  &.is-error {
    :deep(.ivu-select-selection) {
      border-color: #f5222d;
    }
  }
}

.ticket-ds-select__control {
  flex: 1;
  min-width: 0;
}

.ticket-ds-select__option {
  display: flex;
  align-items: center;
}
</style>
