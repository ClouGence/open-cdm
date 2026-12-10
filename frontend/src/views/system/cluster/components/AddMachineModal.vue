<template>
  <div class="add-machine">
    <div v-if="cluster.cloudOrIdcName === CLUSTER_ENV.ALIBABA_CLOUD_HOSTED" class="add-machine__header">
      <Button type="primary" ghost @click="getEcsList()">
        {{ $t('huo-qu-ecs-shi-li') }}
      </Button>
    </div>

    <div v-if="cluster.cloudOrIdcName === CLUSTER_ENV.ALIBABA_CLOUD_HOSTED" class="add-machine__ecs">
      <div class="add-machine__ecs-pane add-machine__ecs-pane--source">
        <div class="add-machine__ecs-toolbar">
          <div class="add-machine__section-title">{{ $t('dai-xuan-ze-ji-qi') }}</div>
          <div class="add-machine__ecs-search">
            <a-input v-model:value="query" :placeholder="$t('qing-shu-ru-miao-shu-ming-cheng')" style="width: 200px" />
            <Button type="primary" @click="handleQuery">{{ $t('cha-xun') }}</Button>
          </div>
        </div>
        <div class="table-container">
          <a-table
            :columns="unSelectedWorkerColumns"
            :data-source="unSelectedWorkers"
            :row-selection="rowSelection"
            :rowKey="(record) => record.instanceId"
            border
            size="small"
            style="flex: 1"
          >
            <template #name="record">
              {{ record.instanceId }}/{{ record.instanceName }}
              <a-popover>
                <cc-iconfont v-if="!record.supported" color="#FF6E0D" name="warning-ghost" />
                <template #content>
                  <div>
                    <div v-for="reason in record.unSupportedReasons" :key="reason">{{ reason }}</div>
                  </div>
                </template>
              </a-popover>
            </template>
            <template #ip="record">
              {{ record.allPublicIp[0] }}
            </template>
            <template #expiredTime="record">
              {{ $filters.formatTime(record.expiredTime, 'YYYY/MM/DD') }}
            </template>
          </a-table>
        </div>
      </div>
      <div class="add-machine__ecs-pane add-machine__ecs-pane--selected">
        <div class="add-machine__ecs-toolbar">
          <div class="add-machine__section-title">{{ $t('yi-xuan-ze-ji-qi') }}</div>
        </div>
        <div class="table-container">
          <a-table :columns="selectedWorkerColumns" :data-source="selectedWorkers" :rowKey="(record) => record.instanceId" size="small">
            <template #name="record">{{ record.instanceId }}/{{ record.instanceName }}</template>
            <template #actions="record">
              <div class="table-row-actions">
                <Button type="text" size="small" @click="handleDeleteMachine(record.instanceId)">
                  {{ $t('shan-chu') }}
                </Button>
              </div>
            </template>
          </a-table>
        </div>
      </div>
    </div>

    <div v-else class="add-machine__guide">
      <div class="add-machine__steps">
        <section class="step-card">
          <div class="step-card__head">
            <span class="step-card__badge">1</span>
            <span class="step-card__title">{{ $t('sheng-cheng-ji-qi-wei-yi-biao-shi') }}</span>
          </div>
          <div class="step-card__visual step-card__visual--id">
            <div class="worker-id-preview">
              <div class="worker-id-preview__bars" aria-hidden="true">
                <span></span>
                <span></span>
                <span></span>
                <span></span>
                <span></span>
                <span></span>
                <span></span>
                <span></span>
                <span></span>
              </div>
              <div class="worker-id-preview__code">{{ workerIdPlaceholder }}</div>
            </div>
          </div>
          <div class="step-card__footer">
            <Button type="primary" class="step-card__cta" :loading="submitting" @click="_handleAddMachine">
              {{ $t('sheng-cheng-ji-qi-wei-yi-biao-shi') }}
            </Button>
          </div>
        </section>

        <section class="step-card">
          <div class="step-card__head">
            <span class="step-card__badge">2</span>
            <span class="step-card__title">{{ $t('cha-kan-pei-zhi-wen-jian') }}</span>
          </div>
          <div class="step-card__visual step-card__visual--table">
            <div class="mini-table-preview" aria-hidden="true">
              <div class="mini-table-preview__header">
                <span>{{ $t('cao-zuo') }}</span>
              </div>
              <div class="mini-table-preview__row">
                <span class="mini-action mini-action--muted">{{ $t('qi-dong') }}</span>
                <span class="mini-action">{{ $t('ting-zhi') }}</span>
                <span class="mini-action mini-action--highlight">{{ $t('cha-kan-pei-zhi-wen-jian') }}</span>
              </div>
            </div>
          </div>
          <p class="step-card__desc">
            {{ $t('jiang-xia-zai-de-ke-hu-duan-ya-suo-bao-dao-qian-yi-ji-qi-bing-jie-ya-zhi-fei-yong-hu-zhu-mu-lu') }}
          </p>
        </section>

        <section class="step-card">
          <div class="step-card__head">
            <span class="step-card__badge">3</span>
            <span class="step-card__title">{{ $t('shi-yong-fei-root-yong-hu-qi-dong-ke-hu-duan') }}</span>
          </div>
          <div class="step-card__commands">
            <div class="cmd-block">
              <div class="cmd-block__label">{{ $t('jiang-huo-qu-de-he-xin-pei-zhi-wen-jian-fu-zhi-dao') }}</div>
              <code class="cmd-block__code">{{ $t('clouddmglobalconfconfproperties-zhong-ti-huan') }}</code>
            </div>
            <div class="cmd-block">
              <div class="cmd-block__label">{{ $t('shi-yong-fei-root-yong-hu-qi-dong-ke-hu-duan') }}</div>
              <code class="cmd-block__code">{{ $t('ke-hu-duan-jie-ya-mu-lu-clouddmsidecarbinstartsidecarsh') }}</code>
            </div>
          </div>
        </section>
      </div>
    </div>

    <div class="add-machine__footer">
      <Button v-if="cluster.cloudOrIdcName === CLUSTER_ENV.ALIBABA_CLOUD_HOSTED" type="primary" @click="handleAddEcs">
        {{ $t('tian-jia') }}
      </Button>
      <Button @click="handleCancelAddWorker">
        {{ $t('guan-bi') }}
      </Button>
    </div>
  </div>
</template>

<script>
import { CLUSTER_ENV } from '@/const';
import { Modal } from 'ant-design-vue';

export default {
  name: 'AddMachineModal',
  props: {
    handleCancelAddWorker: Function,
    handleAddWorker: Function,
    clusterId: Number
  },
  computed: {
    rowSelection() {
      return {
        selectedRowKeys: this.selectedWorkerKeys,
        onChange: (selectedRowKeys, selectedRows) => {
          this.selectedWorkers = selectedRows;
          this.selectedWorkerKeys = selectedRowKeys;
        },
        getCheckboxProps: (record) => ({
          props: {
            disabled: !record.supported
          }
        })
      };
    },
    unSelectedWorkerColumns() {
      const { query } = this.unSelectedWorkerFilter;
      const columns = [
        {
          title: this.$t('shi-li-id-ming-cheng'),
          filteredValue: [query] || null,
          key: 'name',
          onFilter: (value, record) => record.instanceId?.includes(value) || record.instanceName?.includes(value),
          scopedSlots: { customRender: 'name' }
        },
        {
          title: 'IP',
          scopedSlots: { customRender: 'ip' }
        },
        {
          title: this.$t('cao-zuo-xi-tong'),
          key: 'osname',
          dataIndex: 'osname'
        },
        {
          title: 'CPU',
          key: 'cpuCount',
          dataIndex: 'cpuCount'
        },
        {
          title: this.$t('nei-cun'),
          key: 'memoryMb',
          dataIndex: 'memoryMb'
        },
        {
          title: this.$t('guo-qi-shi-jian'),
          scopedSlots: { customRender: 'expiredTime' }
        }
      ];
      return columns;
    }
  },
  data() {
    return {
      query: '',
      submitting: false,
      workerIdPlaceholder: 'worker-xxxxxxxx',
      CLUSTER_ENV,
      cluster: {
        cloudOrIdcName: CLUSTER_ENV.SELF_MAINTENANCE,
        region: ''
      },
      unSelectedWorkers: [{}],
      unSelectedWorkerFilter: {
        query: ''
      },
      selectedWorkerColumns: [
        {
          title: this.$t('shi-li-id-ming-cheng'),
          scopedSlots: { customRender: 'name' }
        },
        {
          title: this.$t('cao-zuo'),
          scopedSlots: { customRender: 'actions' }
        }
      ],
      selectedWorkers: [{}],
      selectedWorkerKeys: [],
      ecsList: []
    };
  },
  methods: {
    handleQuery() {
      this.unSelectedWorkerFilter = { query: this.query };
    },
    async getCluster() {
      const res = await this.$services.dmClusterQueryById({ data: { clusterId: this.clusterId } });
      if (res.success) {
        this.cluster = res.data;
        if (this.cluster.cloudOrIdcName === null) {
          this.cluster.cloudOrIdcName = CLUSTER_ENV.SELF_MAINTENANCE;
        }
        if (!this.cluster.region) {
          this.cluster.region = 'customer';
        }
      }
    },
    async getEcsList() {
      if (!this.cluster.region) {
        Modal.error({
          content: this.$t('qing-xuan-ze-qu-yu')
        });
        return;
      }
      const res = await this.$services.dmAliyunEcsListEcs({
        data: {
          clusterId: this.clusterId,
          region: this.cluster.region
        }
      });

      if (res.success) {
        this.unSelectedWorkers = res.data;
      }
    },
    async _handleAddMachine() {
      const { region, cloudOrIdcName } = this.cluster;
      if (region && cloudOrIdcName) {
        const data = {
          region,
          cloudOrIdcName
        };
        this.submitting = true;
        try {
          await this.handleAddWorker(data);
        } finally {
          this.submitting = false;
        }
      } else {
        this.$Message.error(this.$t('qing-xuan-ze-qu-yu'));
      }
    },
    handleDeleteMachine(instanceKey) {
      this.selectedWorkerKeys = this.selectedWorkerKeys.filter((key) => key !== instanceKey);
      this.selectedWorkers = this.selectedWorkers.filter((worker) => worker.instanceId !== instanceKey);
    },
    async handleAddEcs() {
      const data = {
        clusterId: this.clusterId,
        ecsInstanceIds: this.selectedWorkerKeys,
        region: this.cluster.region
      };

      const res = await this.$services.dmAliyunEcsEcsAddAndInstall({
        data,
        msg: this.$t('tian-jia-ji-qi-cheng-gong')
      });
      if (res.success) {
        this.handleCancelAddWorker();
      }
    }
  },
  created() {
    this.getCluster();
  }
};
</script>

<style lang="less" scoped>
.add-machine {
  display: flex;
  flex-direction: column;
  gap: 20px;
  color: var(--text-primary);
}

.add-machine__header {
  display: flex;
  justify-content: flex-end;
}

.add-machine__section-title {
  color: var(--text-primary);
  font-size: 14px;
  font-weight: 500;
  line-height: 1.4;
}

.add-machine__guide {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.add-machine__steps {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.step-card {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 16px;
  border: 1px solid var(--border-primary);
  border-radius: 8px;
  background: var(--bg-secondary);
  min-width: 0;
}

.step-card__head {
  display: flex;
  align-items: center;
  gap: 8px;
}

.step-card__badge {
  width: 22px;
  height: 22px;
  flex-shrink: 0;
  border-radius: 9999px;
  border: 1px solid var(--border-primary);
  background: var(--bg-tertiary);
  color: var(--text-primary);
  font-size: 12px;
  font-weight: 500;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.step-card__title {
  color: var(--text-primary);
  font-size: 13px;
  font-weight: 500;
  line-height: 1.45;
}

.step-card__visual {
  flex: 1;
  min-height: 112px;
  padding: 14px;
  border: 1px solid var(--border-secondary);
  border-radius: 6px;
  background: var(--bg-tertiary);
  display: flex;
  align-items: center;
  justify-content: center;
}

.worker-id-preview {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  width: 100%;
}

.worker-id-preview__bars {
  display: flex;
  align-items: stretch;
  justify-content: center;
  gap: 4px;
  height: 44px;

  span {
    display: block;
    border-radius: 2px;
    background: color-mix(in srgb, var(--primary-color) 65%, var(--text-tertiary));
    width: 3px;

    &:nth-child(2n) {
      width: 6px;
      opacity: 0.75;
    }

    &:nth-child(3n) {
      width: 2px;
      opacity: 0.55;
    }
  }
}

.worker-id-preview__code {
  padding: 2px 10px;
  border-radius: 4px;
  border: 1px solid var(--border-primary);
  background: var(--bg-card);
  color: var(--text-secondary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  letter-spacing: 0.03em;
}

.mini-table-preview {
  width: 100%;
  border: 1px solid var(--border-primary);
  border-radius: 6px;
  overflow: hidden;
  background: var(--bg-card);
}

.mini-table-preview__header {
  padding: 6px 10px;
  border-bottom: 1px solid var(--border-secondary);
  background: var(--bg-secondary);
  color: var(--text-tertiary);
  font-size: 11px;
  font-weight: 600;
}

.mini-table-preview__row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 10px;
}

.mini-action {
  color: var(--primary-color);
  font-size: 12px;
  line-height: 18px;

  &--muted {
    color: var(--text-disabled);
  }

  &--highlight {
    padding: 1px 6px;
    border-radius: 4px;
    border: 1px solid color-mix(in srgb, var(--primary-color) 45%, var(--border-primary));
    background: var(--sidebar-active-bg);
    font-weight: 500;
  }
}

.step-card__desc {
  margin: 0;
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.65;
}

.step-card__footer {
  margin-top: auto;
}

.step-card__cta {
  width: 100%;
}

.step-card__commands {
  display: flex;
  flex-direction: column;
  gap: 12px;
  flex: 1;
}

.cmd-block {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.cmd-block__label {
  color: var(--text-secondary);
  font-size: 12px;
  line-height: 1.5;
}

.cmd-block__code {
  display: block;
  padding: 8px 10px;
  border: 1px solid var(--border-secondary);
  border-radius: 6px;
  background: var(--bg-tertiary);
  color: var(--text-primary);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, 'Liberation Mono', monospace;
  font-size: 12px;
  line-height: 1.55;
  word-break: break-all;
}

.add-machine__ecs {
  display: flex;
  gap: 16px;
}

.add-machine__ecs-pane {
  display: flex;
  flex-direction: column;
  gap: 10px;
  min-width: 0;

  &--source {
    flex: 2;
  }

  &--selected {
    flex: 1;
  }
}

.add-machine__ecs-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  min-height: 32px;
}

.add-machine__ecs-search {
  display: flex;
  align-items: center;
  gap: 8px;
}

.add-machine__footer {
  display: flex;
  justify-content: center;
  gap: 10px;
  padding-top: 14px;
  border-top: 1px solid var(--border-secondary);
}

@media (max-width: 820px) {
  .add-machine__steps {
    grid-template-columns: 1fr;
  }

  .add-machine__ecs {
    flex-direction: column;
  }
}
</style>
