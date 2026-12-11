<template>
  <CCModal
    :model-value="true"
    :title="$t('yi-jiao-yong-hu-zi-yuan')"
    :width="520"
    :mask-closable="false"
    :closable="!busy"
    :keyboard="!busy"
    @on-cancel="close"
  >
    <div class="transfer-content">
      <p v-if="step === 1 && initialItems && items.length" class="transfer-message">{{ $t('resource-transfer-delete-remaining', [items.length]) }}</p>
      <Form label-position="top" class="transfer-accounts">
        <FormItem :label="$t('resource-transfer-source')">
          <div class="transfer-source">{{ accountLabel(source) }}</div>
        </FormItem>
        <FormItem :label="$t('resource-transfer-recipient')">
          <template v-if="step === 1">
            <Select v-model="targetUid" filterable clearable :loading="loadingRecipients">
              <Option v-for="account in recipients" :key="account.uid" :value="account.uid" :label="accountLabel(account)">
                {{ accountLabel(account) }}
              </Option>
            </Select>
            <div v-if="recipientsFailed" class="transfer-feedback">
              <span>{{ $t('resource-transfer-load-failed') }}</span>
              <Button type="text" size="small" @click="loadRecipients">{{ $t('shua-xin') }}</Button>
            </div>
          </template>
          <div v-else class="transfer-source">{{ recipientLabel }}</div>
        </FormItem>
      </Form>
      <Spin v-if="loading" />
      <p v-else-if="loadFailed">{{ $t('resource-transfer-load-failed') }}</p>
      <p v-else-if="!items.length">{{ $t('resource-transfer-empty') }}</p>
      <section v-else class="transfer-resources">
        <div class="transfer-resources__title">{{ $t('resource-transfer-resources') }}</div>
        <div class="transfer-tree" data-native-scrollbar>
          <a-tree
            :checked-keys="treeCheckedKeys"
            v-model:expandedKeys="treeExpandedKeys"
            :tree-data="treeData"
            :checkable="step === 1"
            check-strictly
            block-node
            :selectable="false"
            :disabled="saving"
            @check="handleCheck"
          >
            <template #title="{ title, count, archived, note }">
              <div class="transfer-tree__row">
                <span>{{ title }}</span>
                <Tag v-if="archived" class="transfer-tree__tag" color="default">{{ $t('cicd-yi-gui-dang') }}</Tag>
                <Poptip v-if="note" trigger="hover" transfer popper-class="description-popup" :content="$t(note)">
                  <span class="transfer-tree__help" @click.stop>
                    <Icon type="ios-help-circle-outline" :size="16" role="img" :aria-label="$t('shuo-ming')" />
                  </span>
                </Poptip>
                <span v-if="count" class="transfer-tree__count">{{ $t('resource-transfer-item-count', [count]) }}</span>
              </div>
            </template>
          </a-tree>
        </div>
      </section>
    </div>
    <template #footer>
      <Button v-if="step === 1" :disabled="busy" @click="close">{{ $t('guan-bi') }}</Button>
      <Button v-if="step === 1" type="primary" :disabled="busy || loading || loadFailed || !targetUid || !selectedKeys.length" @click="preview">
        {{ $t('resource-transfer-preview') }}
      </Button>
      <Button v-if="step === 2" :disabled="busy" @click="back">{{ $t('shang-yi-bu') }}</Button>
      <Button v-if="step === 2" type="primary" :loading="saving" :disabled="busy" @click="submit">
        {{ $t('resource-transfer-confirm') }}
      </Button>
    </template>
  </CCModal>
</template>

<script>
import CCModal from '@/components/ui/CCModal.vue';

const SELECTION_LIMIT = 100;
const RESOURCE_TYPES = [
  { type: 'SCRIPT', label: 'resource-transfer-scripts', note: 'resource-transfer-rename-note' },
  { type: 'RELEASE_FLOW', label: 'resource-transfer-flows', note: 'resource-transfer-flow-recipient-note' },
  { type: 'TICKET', label: 'gong-dan', note: 'resource-transfer-ticket-recipient-note' }
];

export default {
  components: { CCModal },
  props: {
    source: { type: Object, required: true },
    initialItems: { type: Array, default: null }
  },
  emits: ['close'],
  data() {
    return {
      items: this.initialItems || [],
      accounts: [],
      loadingRecipients: false,
      recipientsFailed: false,
      expandedKeys: ['ALL'],
      previewExpandedKeys: [],
      targetUid: '',
      selectedKeys: [],
      loading: false,
      loadFailed: false,
      saving: false,
      step: 1
    };
  },
  computed: {
    busy() {
      return this.saving;
    },
    recipients() {
      return this.accounts.filter((account) => account.uid !== this.source.uid && !account.disable);
    },
    groups() {
      return RESOURCE_TYPES.map((resource) => ({
        ...resource,
        items: this.items.filter((item) => item.type === resource.type)
      })).filter((resource) => resource.items.length);
    },
    itemKeys() {
      return new Set(this.items.map((item) => this.itemKey(item)));
    },
    recipientLabel() {
      const account = this.accounts.find((item) => item.uid === this.targetUid);
      return account ? this.accountLabel(account) : '';
    },
    // The confirm step only shows what is about to be handed over.
    selectedItems() {
      return this.items.filter((item) => this.selectedKeys.includes(this.itemKey(item)));
    },
    treeData() {
      const items = this.step === 1 ? this.items : this.selectedItems;
      const children = RESOURCE_TYPES.map((resource) => {
        const groupItems = items.filter((item) => item.type === resource.type);
        return {
          key: resource.type,
          title: this.$t(resource.label),
          count: groupItems.length,
          note: resource.note,
          children: groupItems.map((item) => ({
            key: this.itemKey(item),
            title: item.name,
            archived: item.archived
          }))
        };
      }).filter((group) => group.count);
      return [{ key: 'ALL', title: this.$t('quan-bu'), count: items.length, children }];
    },
    // The preview step has its own expand state: every group starts expanded and the user can collapse any of them.
    treeExpandedKeys: {
      get() {
        if (this.step === 2) return this.previewExpandedKeys;
        return this.expandedKeys;
      },
      set(keys) {
        if (this.step === 2) {
          this.previewExpandedKeys = keys;
          return;
        }
        this.expandedKeys = keys;
      }
    },
    treeCheckedKeys() {
      const selected = new Set(this.selectedKeys);
      const checked = [...selected];
      const halfChecked = [];
      const groups = [{ type: 'ALL', items: this.items }, ...this.groups];
      for (const group of groups) {
        const count = group.items.filter((item) => selected.has(this.itemKey(item))).length;
        if (count && count === group.items.length) checked.push(group.type);
        else if (count) halfChecked.push(group.type);
      }
      return { checked, halfChecked };
    }
  },
  mounted() {
    this.loadItems();
    this.loadRecipients();
  },
  methods: {
    close() {
      if (!this.busy) this.$emit('close');
    },
    itemKey(item) {
      return `${item.type}:${item.id}`;
    },
    accountLabel({ username, account, bindAccount, uid }) {
      const identifier = account || bindAccount || uid;
      return username && username !== identifier ? `${username} (${identifier})` : identifier;
    },
    handleCheck(_, { node, checked }) {
      const key = node.key;
      const keys = this.itemKeys.has(key) ? [key] : this.items.filter((item) => key === 'ALL' || item.type === key).map(this.itemKey);
      if (!checked) {
        const removed = new Set(keys);
        this.selectedKeys = this.selectedKeys.filter((selected) => !removed.has(selected));
        return;
      }
      const selected = [...new Set([...this.selectedKeys, ...keys])];
      if (selected.length > SELECTION_LIMIT) {
        this.$Message.warning(this.$t('resource-transfer-selection-limit'));
      }
      this.selectedKeys = selected.slice(0, SELECTION_LIMIT);
    },
    async loadItems() {
      this.loading = true;
      this.loadFailed = false;
      try {
        const res = await this.$services.rdpUserManagerListTransferResources({ data: { sourceUid: this.source.uid } });
        if (res.success) {
          this.items = res.data;
          this.selectedKeys = this.selectedKeys.filter((key) => this.itemKeys.has(key));
        } else {
          this.loadFailed = true;
        }
      } catch {
        this.loadFailed = true;
      } finally {
        this.loading = false;
      }
    },
    async loadRecipients() {
      this.loadingRecipients = true;
      this.recipientsFailed = false;
      try {
        const res = await this.$services.rdpUserManagerListSubAccounts({ data: { roleId: 0 } });
        if (res.success) this.accounts = res.data;
        else this.recipientsFailed = true;
      } catch {
        this.recipientsFailed = true;
      } finally {
        this.loadingRecipients = false;
      }
    },
    preview() {
      if (this.loading || this.loadFailed || !this.targetUid || !this.selectedKeys.length) return;
      this.step = 2;
      this.previewExpandedKeys = ['ALL', ...this.treeData[0].children.map((group) => group.key)];
    },
    back() {
      if (!this.busy) this.step = 1;
    },
    async submit() {
      if (this.saving) return;
      this.saving = true;
      try {
        const items = this.selectedItems.map(({ id, type }) => ({ id, type }));
        const res = await this.$services.rdpUserManagerTransferResources({
          data: { sourceUid: this.source.uid, targetUid: this.targetUid, items },
          msg: this.$t('resource-transfer-success')
        });
        if (res.success) {
          this.$emit('close');
          return;
        }
        // The selection may be stale after a failure, so go back and reload it.
        this.step = 1;
        await this.loadItems();
      } finally {
        this.saving = false;
      }
    }
  }
};
</script>

<style scoped lang="less">
.transfer-content {
  display: flex;
  max-height: 65vh;
  flex-direction: column;
  gap: 16px;
  overflow: auto;
}
.transfer-resources {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.transfer-accounts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}
.transfer-accounts :deep(.ivu-form-item) {
  margin-bottom: 0;
}
.transfer-source {
  display: flex;
  min-height: 32px;
  align-items: center;
  overflow-wrap: anywhere;
}
.transfer-resources__title {
  color: var(--text-primary);
  font-size: 16px;
  font-weight: 500;
}
.transfer-tree {
  max-height: 50vh;
  padding: 8px 12px;
  overflow: auto;
  border-radius: 8px;
  background: var(--bg-secondary);
}
.transfer-tree__row {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  overflow-wrap: anywhere;
}
.transfer-tree__count {
  margin-left: auto;
  color: var(--text-secondary);
}
.transfer-tree__tag {
  margin: 0;
}
.transfer-tree__help {
  display: inline-flex;
  align-items: center;
  color: var(--text-secondary);
  cursor: help;
}
.transfer-feedback {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}
@media (max-width: 560px) {
  .transfer-accounts {
    grid-template-columns: minmax(0, 1fr);
  }
}
// Same look as the global overlay scrollbar (styles/app.less, .cc-gsb-thumb): a 6px translucent pill that
// turns wider and darker on hover. The global one is rendered below modals, so this area draws its own.
.transfer-tree::-webkit-scrollbar {
  width: 10px;
}

.transfer-tree::-webkit-scrollbar-track {
  background: transparent;
}

.transfer-tree::-webkit-scrollbar-thumb {
  border: 2px solid transparent;
  border-radius: 999px;
  background: rgba(17, 24, 39, 0.22);
  background-clip: padding-box;
}

.transfer-tree::-webkit-scrollbar-thumb:hover,
.transfer-tree::-webkit-scrollbar-thumb:active {
  border: 0;
  background: rgba(17, 24, 39, 0.36);
}

[data-theme='dark'] .transfer-tree::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.22);
}

[data-theme='dark'] .transfer-tree::-webkit-scrollbar-thumb:hover,
[data-theme='dark'] .transfer-tree::-webkit-scrollbar-thumb:active {
  border: 0;
  background: rgba(255, 255, 255, 0.36);
}

.transfer-tree :deep(.ant-tree) {
  color: var(--text-primary);
  background: transparent;
}
.transfer-tree :deep(.ant-tree-title) {
  display: block;
  min-width: 0;
  white-space: normal;
}
</style>
