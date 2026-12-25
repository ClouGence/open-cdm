<script lang="jsx">
import appLogger from '@/utils/logger';
import { DisconnectOutlined, DoubleLeftOutlined, LinkOutlined, ReloadOutlined, SearchOutlined } from '@ant-design/icons-vue';
import ContextMenu from '@imengyu/vue3-context-menu';
import { resolveBrowserMenuLabel } from '@/utils/browserMenuI18n';
import VTree from '@wsfe/vue-tree';
import { mapGetters } from 'vuex';
import copyMixin from '@/mixins/copyMixin';
import datasourceMixin from '@/mixins/datasourceMixin';
import { ACTION_TYPE, TAB_TYPE } from '@/const';
import browseMixin from '@/mixins/browseMixin';
import { NODE_TYPE, DS_RIGHT_CLICK_MENU_ITEM } from '@/utils';
import utilMixin from '@/mixins/utilMixin';
import { clearAllPending } from '@/services/http/cancelRequest';
import AddDataSource from '@/views/dataSource/AddDataSource';
import TreeNodeLabel from '@/views/sql/components/TreeNodeLabel';
import SqlLoadingSkeleton from '@/views/sql/components/SqlLoadingSkeleton';

const DATASOURCE_EXPANDED_KEYS_KEY = 'clouddm_datasource_expanded_keys';
const SEARCH_PANEL_EXPANDED_WIDTH = 280;
const SIDEBAR_ANIMATION_DURATION = 260;

export default {
  name: 'DataSourceTree',
  emits: ['sidebar-state-change'],
  mixins: [copyMixin, datasourceMixin, browseMixin, utilMixin],
  components: {
    AddDataSource,
    DoubleLeftOutlined,
    SearchOutlined,
    SqlLoadingSkeleton,
    VTree
  },
  props: {
    loading: Boolean,
    currentTab: Object,
    listLevels: Function,
    listLeaf: Function,
    detailLevels: Function,
    treeData: Array,
    setLoading: Function,
    getDataSourceList: Function,
    getNodeData: Function,
    getNodeByKey: Function,
    handleAddTab: Function,
    refreshTabSelectOptions: Function,
    getWorkspaceConnection: Function,
    handleWorkspaceConnection: Function
  },
  watch: {
    loading(loading) {
      if (!loading) this.$nextTick(this.checkTreeDataAndToggle);
    },
    treeData: {
      handler(newData) {
        // Delay checking v-tree actual data status
        this.$nextTick(() => {
          this.checkTreeDataAndToggle();
        });
      },
      immediate: true
    },
    hide: {
      handler(hidden) {
        this.$emit('sidebar-state-change', hidden);
      },
      immediate: true
    }
  },
  data() {
    const storedHide = this.getStoredHideState();
    const storedExpandedKeys = this.getStoredExpandedKeys();
    let initialWidth = 250;
    if (storedHide) initialWidth = 0;
    return {
      testDsMsg: '',
      showAddDsModal: false,
      isInitialized: false,
      advancedSetting: [
        {
          value: 'delimited',
          label: this.$t('shi-yong-xian-ding-fu-bao-guo-shu-ju-ku-dui-xiang-ming')
        },
        {
          value: 'usingExists',
          label: this.$t('shi-yong-if-exists-zi-ju')
        },
        {
          value: 'cascade',
          label: this.$t('shi-yong-cascade-zi-ju-jin-hang-qiang-zhi-shan-chu')
        },
        {
          value: 'restrict',
          label: this.$t('shi-yong-restrict-zi-ju-zai-xian-zhi-tiao-jian-xia-shan-chu')
        },
        {
          value: 'purge',
          label: this.$t('shi-yong-purge-zi-ju-jin-hang-zi-yuan-hui-shou')
        },
        {
          value: 'truncateUseDelete',
          label: this.$t('shi-yong-delete-yu-ju-ti-dai-truncate-yu-ju')
        }
      ],
      scrollY: 0,
      top: 0,
      saveScroll: true,
      menuModal: {
        options: {
          delimited: false,
          usingExists: false,
          cascade: false,
          restrict: false,
          purge: false,
          truncateUseDelete: false
        },
        collapseKey: '',
        actionData: {},
        show: false,
        title: '',
        content: '',
        name: '',
        preName: '',
        showNameInput: false,
        sql: '',
        permission: false
      },
      doActionLoading: false,
      showEditDsDescModal: false,
      showDeleteInstanceModal: false,
      dsDesc: '',
      actionType: '',
      genActionData: null,
      TAB_TYPE,
      expandedKeys: storedExpandedKeys || [],
      hasStoredExpandedKeys: !!storedExpandedKeys,
      suspendExpandedKeysSync: false,
      restoreExpandedKeysTimer: null,
      restoreExpandedKeysGeneration: 0,
      unmounting: false,
      selectedNode: null,
      hide: storedHide,
      dataSourceWidth: initialWidth,
      preDataSourceWidth: 250,
      refreshingTree: false,
      sidebarAnimating: false,
      sidebarClosing: false,
      sidebarOpening: false,
      searchKey: '',
      showTicketModal: false,
      ticketSubmitting: false,
      rawSqlToSubmit: '',
      ticketData: {
        ticketTitle: '',
        description: ''
      },
      ticketRuleValidate: {
        ticketTitle: [
          {
            required: true,
            message: this.$t('biao-ti-bu-neng-wei-kong'),
            trigger: 'blur'
          }
        ],
        description: [
          {
            required: true,
            message: this.$t('xu-qiu-miao-shu-bu-neng-wei-kong'),
            trigger: 'blur'
          }
        ]
      }
    };
  },
  computed: {
    ...mapGetters(['isDesktop', 'getMenus', 'getBrowserMenus', 'getLevels', 'isDark'])
  },
  mounted() {
    this.unmounting = false;
    const dataSourceTreeList = $('.datasource-tree .ctree-tree__scroll-area');
    if (dataSourceTreeList && dataSourceTreeList.length) {
      dataSourceTreeList[0].addEventListener('scroll', this.handleSetScrollTop, true);
    }
  },
  beforeUnmount() {
    this.unmounting = true;
    this.restoreExpandedKeysGeneration++;
    if (this.restoreExpandedKeysTimer) {
      window.clearTimeout(this.restoreExpandedKeysTimer);
      this.restoreExpandedKeysTimer = null;
    }
    const dataSourceTreeList = $('.datasource-tree .ctree-tree__scroll-area');
    if (dataSourceTreeList && dataSourceTreeList.length) {
      dataSourceTreeList[0].removeEventListener('scroll', this.handleSetScrollTop, true);
    }
  },
  methods: {
    // Retrieving stored hidden status
    getStoredHideState() {
      try {
        const stored = localStorage.getItem('clouddm_datasource_hide');
        return stored === 'true';
      } catch (e) {
        return false;
      }
    },
    // Save Hidden Status
    saveHideState(hide) {
      try {
        localStorage.setItem('clouddm_datasource_hide', hide.toString());
      } catch (e) {
        appLogger.warn('Failed to save hide state:', e);
      }
    },
    getStoredExpandedKeys() {
      try {
        const stored = localStorage.getItem(DATASOURCE_EXPANDED_KEYS_KEY);
        if (!stored) {
          return null;
        }
        const keys = JSON.parse(stored);
        if (!Array.isArray(keys)) {
          return null;
        }
        const expandedKeys = [];
        keys.forEach((key) => {
          if (typeof key === 'string' && key) {
            expandedKeys.push(key);
          }
        });
        return expandedKeys;
      } catch (e) {
        return null;
      }
    },
    saveExpandedKeys() {
      this.hasStoredExpandedKeys = true;
      try {
        localStorage.setItem(DATASOURCE_EXPANDED_KEYS_KEY, JSON.stringify(this.expandedKeys));
      } catch (e) {
        appLogger.warn('Failed to save datasource expanded keys:', e);
      }
    },
    getTreeKeyDepth(key) {
      const matches = key.match(/\.`/g);
      return matches ? matches.length : 0;
    },
    pushTreeKeyWithParents(key, keys) {
      const parts = key.split(/\.(?=`)/);
      for (let i = 1; i <= parts.length; i++) {
        const parentKey = parts.slice(0, i).join('.');
        if (!keys.includes(parentKey)) {
          keys.push(parentKey);
        }
      }
    },
    expandFirstEnvironment() {
      const treeData = this.$refs.tree?.getTreeData?.() || [];
      const firstKey = treeData[0]?.key;
      if (firstKey) {
        this.$refs.tree.setExpand(firstKey, true, true);
      }
    },
    async restoreExpandedKeys() {
      if (!this.hasStoredExpandedKeys || !this.expandedKeys.length) {
        return;
      }
      const generation = this.restoreExpandedKeysGeneration;
      const keys = [];
      this.expandedKeys.forEach((key) => {
        this.pushTreeKeyWithParents(key, keys);
      });
      keys.sort((left, right) => this.getTreeKeyDepth(left) - this.getTreeKeyDepth(right));
      for (let i = 0; i < keys.length; i++) {
        const key = keys[i];
        let expanded = false;
        for (let retry = 0; retry < 30 && !expanded; retry++) {
          const tree = this.$refs.tree;
          if (this.unmounting || generation !== this.restoreExpandedKeysGeneration || !tree) {
            return;
          }
          const node = tree.getNode(key);
          if (node) {
            if (!node.INSTANCE || !this.getWorkspaceConnection(node.INSTANCE.id).blocked) {
              tree.setExpand(key, true, true);
            }
            expanded = true;
          } else {
            await new Promise((resolve) => setTimeout(resolve, 150));
          }
        }
      }
    },
    checkTreeDataAndToggle() {
      if (!this.$refs.tree || this.loading) {
        return;
      }

      const treeData = this.$refs.tree.getTreeData();
      const hasData = treeData && treeData.length > 0;
      appLogger.debug('v-tree data check:', hasData, treeData);
      if (!hasData) {
        if (this.isInitialized && !this.refreshingTree && !this.getStoredHideState()) {
          this.hide = true;
          this.dataSourceWidth = 0;
        }
        this.isInitialized = true;
        return;
      }

      const storedHide = this.getStoredHideState();
      if (storedHide) {
        if (this.hide !== true || this.dataSourceWidth !== 0) {
          this.hide = true;
          this.dataSourceWidth = 0;
        }
        return;
      }

      let targetWidth = this.dataSourceWidth;
      if (targetWidth <= 0) {
        targetWidth = this.preDataSourceWidth || 250;
      }
      if (this.hide !== false || this.dataSourceWidth !== targetWidth) {
        this.hide = false;
        this.dataSourceWidth = targetWidth;
      }
      this.isInitialized = true;
    },
    async submitTicket() {
      if (this.ticketSubmitting) {
        return;
      }
      this.ticketSubmitting = true;
      try {
        const valid = await this.$refs.ticketContent.validate().then(
          () => true,
          () => false
        );
        if (!valid) {
          return;
        }
        const { node } = this.currentTab;
        const dbLevels = this.browseGenLevelsData(node);
        if (this.actionType === DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_DROP) {
          dbLevels.splice(dbLevels.length - 1, 1, '');
        }
        const data = {
          dbLevels,
          contentType: 'INLINE',
          rawSql: this.rawSqlToSubmit,
          description: this.ticketData.description,
          ticketTitle: this.ticketData.ticketTitle,
          force: true
        };
        const res = await this.$services.dmTicketCreate({ data, modal: false });
        if (res.success) {
          this.$Message.success({
            content: this.$t('ti-jiao-cheng-gong'),
            duration: 8000,
            action: {
              label: this.$t('dian-ji-tiao-zhuan-zhi-gong-dan'),
              onClick: () => this.$router.push(`/ticket/${res.data?.ticketId}`)
            }
          });
          this.handleCloseModal();
          this.showTicketModal = false;
        } else if (res.success === false) {
          this.$Message.error(res.msg || this.$t('xi-tong-yi-chang'));
        }
      } finally {
        this.ticketSubmitting = false;
      }
    },
    handleSetTestDsMsg(msgContent) {
      this.testDsMsg = msgContent;
    },
    handleSetScrollTop(e) {
      this.scrollY = e.target.scrollTop;
    },
    handleEleScroll(top) {
      const eleList = $('.datasource-tree .ctree-tree__scroll-area');
      if (eleList && eleList.length) {
        eleList[0].scrollTo({ top });
      }
    },
    async handleDeleteInstance() {
      const res = await this.$services.dmBrowseActionsInstanceDelete({
        data: {
          levels: this.browseGenLevelsData(this.selectedNode)
        }
      });

      if (res.success) {
        this.$message.success(this.$t('shan-chu-shu-ju-yuan-cheng-gong'));
        this.$refs.tree.remove(this.selectedNode.key);
        this.handleCloseModal();
      }
    },
    async handleRefreshTree() {
      const currentWidth = this.$el.getBoundingClientRect().width;
      if (!this.hide && currentWidth > 0) {
        this.dataSourceWidth = currentWidth;
        this.preDataSourceWidth = currentWidth;
      }
      this.scrollY = 0;
      this.searchKey = '';
      this.refreshingTree = true;
      try {
        await this.getDataSourceList();
      } finally {
        await this.$nextTick();
        this.refreshingTree = false;
        this.checkTreeDataAndToggle();
      }
    },
    handleMenuNameChange(e) {
      if (e.target.value !== this.menuModal.name) {
        this.menuModal.sql = '';
        this.menuModal.permission = false;
        this.menuModal.danger = false;
        this.menuModal.actionData = {};
      }
      this.menuModal.name = e.target.value;
    },
    handleMenuOptionChange(key, e) {
      if (e.target.checked !== this.menuModal.options[key]) {
        this.menuModal.sql = '';
        this.menuModal.permission = false;
        this.menuModal.danger = false;
        this.menuModal.actionData = {};
      }
      this.menuModal.options[key] = e.target.checked;
    },
    async handleDoAction() {
      const callback = async () => {
        let currentNode = {};
        switch (this.actionType) {
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_RENAME:
            break;
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_DROP:
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_DROP:
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_DROP:
            this.$refs.tree.remove(this.selectedNode.key);
            this.refreshTabSelectOptions(this.selectedNode._parent.key);
            break;
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_CREATE:
            if (this.selectedNode.nodeType === NODE_TYPE.CATALOG) {
              const parentNode = this.selectedNode._parent;
              currentNode = {
                ...this.selectedNode,
                [NODE_TYPE.CATALOG]: {
                  id: this.menuModal.name,
                  name: this.menuModal.name,
                  attr: {}
                },
                isNew: true,
                isLeaf: false,
                title: this.menuModal.name,
                popTip: `${parentNode.popTip}.${this.menuModal.name}`,
                key: `${parentNode.key}.\`${this.menuModal.name}\``,
                children: [],
                icon: NODE_TYPE.CATALOG,
                nodeType: NODE_TYPE.CATALOG,
                levels: this.selectedNode.levels
              };
              this.$refs.tree.insertAfter(currentNode, this.selectedNode.key);
              this.$refs.tree.setSelected(currentNode.key, true);
              // this.insertNode(parentNode.key, this.selectedNode.key, currentNode);
              // const refreshCache = true;
              // await this.listLevels(
              //   currentNode,
              //   {},
              //   () => {},
              //   () => {},
              //   refreshCache
              // );
            } else {
              if (this.selectedNode.children.length) {
                const parentNode = this.selectedNode;
                currentNode = {
                  ...this.selectedNode,
                  [NODE_TYPE.CATALOG]: {
                    id: this.menuModal.name,
                    name: this.menuModal.name,
                    attr: {}
                  },
                  isNew: true,
                  isLeaf: true,
                  title: this.menuModal.name,
                  popTip: `${parentNode.popTip}.${this.menuModal.name}`,
                  key: `${parentNode.key}.\`${this.menuModal.name}\``,
                  children: [],
                  icon: NODE_TYPE.CATALOG,
                  nodeType: NODE_TYPE.CATALOG,
                  levels: this.selectedNode.children[0].levels
                };
                this.$refs.tree.insertBefore(currentNode, this.selectedNode.children[0].key);
                this.$refs.tree.setSelected(currentNode.key, true);
                // this.insertNode(parentNode.key, null, currentNode);
              } else {
                await this.getNodeData(this.selectedNode, {
                  selected: `${this.selectedNode.key}.\`${this.menuModal.name}\``
                });
              }
            }
            this.menuModal.name = '';
            this.menuModal.preName = '';
            break;
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_RENAME:
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_RENAME:
            const node = this.getNodeByKey(this.treeData, this.selectedNode.key);
            node.title = this.menuModal.name;
            node[node.nodeType].id = this.menuModal.name;
            node[node.nodeType].name = this.menuModal.name;
            node.key = `${node.parentKey}.\`${this.menuModal.name}\``;
            node.popTip = `${node.parentPoptip}.\`${this.menuModal.name}\``;
            if (node.children && node.children.length) {
              node.children.forEach((child) => {
                child.parentKey = node.key;
                child.parentPoptip = node.popTip;
                child.key = `${node.key}.\`${child.title}\``;
                child.popTip = `${node.popTip}.\`${child.title}\``;
              });
            }
            this.handleSetExpandedKeys(node);
            await this.handleSetData(this.treeData);
            this.handleSetSelected(node.key);
            if (this.actionType === DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_RENAME) {
              this.refreshTabSelectOptions(node.parentKey);
            }
            break;
          case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_CREATE:
            if (this.selectedNode.nodeType === NODE_TYPE.SCHEMA) {
              appLogger.debug(this.selectedNode);
              const parentNode = this.selectedNode._parent;
              currentNode = {
                ...this.selectedNode,
                [NODE_TYPE.SCHEMA]: {
                  id: this.menuModal.name,
                  name: this.menuModal.name,
                  attr: {}
                },
                isNew: true,
                isLeaf: true,
                title: this.menuModal.name,
                popTip: `${parentNode.popTip}.${this.menuModal.name}`,
                key: `${parentNode.key}.\`${this.menuModal.name}\``,
                children: [],
                icon: NODE_TYPE.SCHEMA,
                nodeType: NODE_TYPE.SCHEMA,
                levels: this.selectedNode.levels
              };
              this.$refs.tree.insertAfter(currentNode, this.selectedNode.key);
              this.$refs.tree.setSelected(currentNode.key, true);
              this.refreshTabSelectOptions(this.selectedNode._parent.key);
            } else {
              if (this.selectedNode.children.length) {
                const parentNode = this.selectedNode;
                currentNode = {
                  ...this.selectedNode,
                  [NODE_TYPE.SCHEMA]: {
                    id: this.menuModal.name,
                    name: this.menuModal.name,
                    attr: {}
                  },
                  isNew: true,
                  isLeaf: true,
                  title: this.menuModal.name,
                  popTip: `${parentNode.popTip}.${this.menuModal.name}`,
                  key: `${parentNode.key}.\`${this.menuModal.name}\``,
                  children: [],
                  icon: NODE_TYPE.SCHEMA,
                  nodeType: NODE_TYPE.SCHEMA,
                  levels: this.selectedNode.children[0].levels
                };
                this.$refs.tree.insertBefore(currentNode, this.selectedNode.children[0].key);
                this.$refs.tree.setSelected(currentNode.key, true);
              } else {
                await this.getNodeData(this.selectedNode, {
                  selected: `${this.selectedNode.key}.\`${this.menuModal.name}\``
                });
              }
            }
            this.menuModal.name = '';
            this.menuModal.preName = '';
            break;
          default:
            break;
        }

        this.handleCloseModal();
        this.doActionLoading = false;
        this.$message.success(this.$t('cao-zuo-cheng-gong'));
      };
      const callbackFail = () => {
        this.doActionLoading = false;
      };
      this.doActionLoading = true;
      await this.browseDoAction(this.menuModal.actionData, callback, callbackFail);
    },
    async handleDblClick(node) {
      if (node.nodeType === NODE_TYPE.INSTANCE) {
        const connection = this.getWorkspaceConnection(node.INSTANCE.id);
        if (connection.busy) return;
        if (connection.status !== 'connected' && !(await this.handleWorkspaceConnection('open', node))) return;
        if (this.getLevels(node.INSTANCE.attr.dsType).length > node.levels.length) {
          this.$refs.tree.setExpand(node.key, true);
          return;
        }
      }
      if (node.isLeaf) {
        this.handleAddTab(TAB_TYPE.QUERY, node);
      }
    },
    handleSetExpandedKeys(node) {
      appLogger.debug('expand key', node.key);
      const { key } = node;
      if (this.isExpandedKey(node)) {
        this.expandedKeys = this.expandedKeys.filter((k) => k !== key);
      } else {
        this.expandedKeys.push(key);
      }
      this.saveExpandedKeys();
    },
    isExpandedKey(node) {
      return this.expandedKeys.includes(node.key);
    },
    handleCloseModal() {
      if (this.$refs.addDatasource) {
        this.testDsMsg = '';
        this.$refs.addDatasource.handleSetEmptyDatasourceForm();
      }
      this.menuModal = {
        options: {
          delimited: false,
          usingExists: false,
          cascade: false,
          restrict: false,
          purge: false,
          truncateUseDelete: false
        },
        actionData: {},
        show: false,
        title: '',
        content: '',
        name: '',
        preName: '',
        sql: '',
        permission: false
      };
      this.dsDesc = '';
      this.doActionLoading = false;
      this.showEditDsDescModal = false;
      this.showDeleteInstanceModal = false;
      this.showAddDsModal = false;
      clearAllPending();
    },
    async handleSetData(data, search = false) {
      this.top = this.scrollY;
      appLogger.debug('handleSetData', this.$refs);
      const tree = this.$refs.tree;
      if (this.unmounting || !tree) {
        return;
      }
      const expandedKeys = this.expandedKeys.slice();
      this.suspendExpandedKeysSync = true;
      try {
        await tree.setData(data);
      } catch (e) {
        this.suspendExpandedKeysSync = false;
        throw e;
      }
      if (this.unmounting || !this.$refs.tree) {
        this.suspendExpandedKeysSync = false;
        return;
      }
      this.expandedKeys = expandedKeys;
      const restoreDelay = this.hasStoredExpandedKeys ? 500 : 0;
      if (this.restoreExpandedKeysTimer) {
        window.clearTimeout(this.restoreExpandedKeysTimer);
      }
      const generation = ++this.restoreExpandedKeysGeneration;
      this.restoreExpandedKeysTimer = window.setTimeout(async () => {
        try {
          if (this.unmounting || generation !== this.restoreExpandedKeysGeneration || !this.$refs.tree) {
            return;
          }
          this.handleEleScroll(this.top);
          if (search) {
            await this.handleSearch(false);
          }
          // Check tree state after setting data
          this.checkTreeDataAndToggle();
          if (this.hasStoredExpandedKeys) {
            await this.restoreExpandedKeys();
          } else {
            this.expandFirstEnvironment();
          }
        } catch (e) {
          appLogger.warn('Failed to restore datasource tree state:', e);
        } finally {
          this.suspendExpandedKeysSync = false;
          if (generation === this.restoreExpandedKeysGeneration) {
            this.restoreExpandedKeysTimer = null;
          }
        }
      }, restoreDelay);
    },
    async handleUpdateNode(key, node) {
      this.$refs.tree.updateNode(key, node);
    },
    async handleAppendList(key, children) {
      if (key && children) {
        children.forEach((child) => {
          this.$refs.tree.append(child, key);
        });
      }
    },
    handleSetSelected(key, selected = true) {
      this.$refs.tree.setSelected(key, selected);
    },
    handleGetNode(key) {
      return this.$refs.tree.getNode(key);
    },
    handleGetTreeData() {
      return this.$refs.tree.getTreeData();
    },
    collapseWorkspaceInstance(node) {
      const tree = this.$refs.tree;
      const instance = tree.getNode(node.key);
      if (instance) {
        tree.setExpand(node.key, false);
        tree.updateNode(node.key, { children: [] });
        // Clearing children marks the node as loaded and leaf in VTree; reset it for lazy reconnection.
        instance.isLeaf = this.getLevels(instance.INSTANCE.attr.dsType).length <= instance.levels.length;
        instance._loaded = false;
      }
      this.expandedKeys = this.expandedKeys.filter((key) => key !== node.key && !key.startsWith(`${node.key}.`));
      this.saveExpandedKeys();
    },
    renderNode(node) {
      const { title, icon, nodeType, INSTANCE } = node;
      const connection = nodeType === 'INSTANCE' && this.getWorkspaceConnection(INSTANCE.id);
      let connectionColor = 'var(--text-tertiary)';
      if (connection.status === 'failed') connectionColor = 'var(--error-color)';
      if (connection.status === 'connected') connectionColor = 'var(--success-color)';
      return (
        <div class='node'>
          {icon && nodeType === 'INSTANCE' ? (
            <CustomIcon type={INSTANCE.attr.dsType} instanceType={INSTANCE.attr.dsDeployType} />
          ) : nodeType === 'ENV' ? (
            <cc-svg-icon name={icon} size={16} />
          ) : (
            <CustomIcon type={icon} />
          )}
          <TreeNodeLabel
            text={title}
            html={this.highlight(title, this.searchKey)}
            labelStyle={{
              marginLeft: '3px',
              color: `${node.isNew ? 'green' : this.isDark ? '#fff' : '#000'}`,
              fontWeight: `${node.isNew ? 'bold' : 'default'}`
            }}
          />
          {nodeType === 'INSTANCE' && (
            <Tooltip
              placement='right'
              content={this.$t(`sql-connection-${connection.status}`)}
              transfer
              style={{ marginLeft: '4px', marginRight: '3px' }}>
              {connection.busy ? (
                <Icon type='ios-loading' class='workspace-connection-spinner' />
              ) : (
                <Icon
                  type={connection.status === 'connected' ? 'ios-checkmark-circle' : 'ios-close-circle-outline'}
                  size={14}
                  style={{ color: connectionColor }}
                />
              )}
            </Tooltip>
          )}
        </div>
      );
    },
    handleNodeRightClick(node) {
      this.selectedNode = node;
      this.$refs.tree.setSelected(node.key, true);
    },
    async handleExpandLoadNode(node, resolve, reject) {
      if (node?.nodeType === NODE_TYPE.INSTANCE) {
        const connection = this.getWorkspaceConnection(node.INSTANCE.id);
        if (connection.busy) {
          resolve();
          return;
        }
        if (connection.status !== 'connected') {
          let children;
          const opened = await this.handleWorkspaceConnection('open', node, false, (loaded) => {
            children = loaded;
          });
          if (opened) {
            resolve(children);
          } else {
            resolve();
          }
          return;
        }
      }
      await this.getNodeData(node, {}, resolve, reject);
    },
    handleTreeExpand(node) {
      if (this.suspendExpandedKeysSync) {
        return;
      }
      const key = node?.key;
      if (!key) {
        return;
      }
      if (node.expand) {
        if (!this.expandedKeys.includes(key)) {
          this.expandedKeys.push(key);
        }
      } else {
        this.expandedKeys = this.expandedKeys.filter((expandedKey) => expandedKey !== key && !expandedKey.startsWith(`${key}.`));
      }
      this.saveExpandedKeys();
    },
    async handleSearch(scroll = true) {
      await this.$refs.tree.filter(this.searchKey);
      if (scroll && this.treeData[0]) {
        this.$refs.tree.scrollTo(this.treeData[0].key);
      }
    },
    getSidebarAnimationDuration() {
      return window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ? 0 : SIDEBAR_ANIMATION_DURATION;
    },
    handleExpandCompactSearch() {
      if (this.sidebarAnimating) {
        return;
      }

      const currentWidth = this.$el.getBoundingClientRect().width;
      this.dataSourceWidth = currentWidth;
      this.preDataSourceWidth = SEARCH_PANEL_EXPANDED_WIDTH;
      this.sidebarAnimating = true;
      this.sidebarOpening = true;
      this.$nextTick(() => {
        window.requestAnimationFrame(() => {
          this.dataSourceWidth = SEARCH_PANEL_EXPANDED_WIDTH;
          this.$el.style.setProperty('width', `${SEARCH_PANEL_EXPANDED_WIDTH}px`, 'important');
          window.setTimeout(() => {
            this.sidebarOpening = false;
            this.sidebarAnimating = false;
            this.$refs.compactSearchInput?.focus();
          }, this.getSidebarAnimationDuration());
        });
      });
    },
    handleFocus() {
      if (!this.currentTab) {
        return;
      }

      if (!this.currentTab.node || !this.currentTab.node.key) {
        return;
      }

      // Try to locate up to 4 times (data source four maximum depth)
      this.handleScrollToWithRetry(this.currentTab.node.key, 4);
    },

    /**
     * Positioning methods with a retest mechanism
     * @param {string} tagetKey.
     * @param {number} maxRetries Maximum number of retries
     */
    async handleScrollToWithRetry(targetKey, maxRetries) {
      const attemptLocation = async (attempt = 1) => {
        const success = await this.handleScrollToWithAutoExpand(targetKey, 3);

        if (success) {
          return true;
        }

        if (attempt === maxRetries) {
          return false;
        }

        await new Promise((resolve) => setTimeout(resolve, 100));
        return attemptLocation(attempt + 1);
      };

      await attemptLocation();
    },

    /**
     * Resume to target node and scroll to that position
     * @param {string} tagetKey.
     * @param {number} maxRetries Maximum number of retries
     * @returns {bolean} Success
     */
    async handleScrollToWithAutoExpand(targetKey, maxRetries) {
      const targetNode = this.$refs.tree.getNode(targetKey);
      if (targetNode && targetNode.visible) {
        this.$refs.tree.scrollTo(targetKey, 'center');
        this.handleSetSelected(targetKey);
        return true;
      }

      // No node found. Straight back.
      const pathKeys = this.extractPathKeys(targetKey);
      const expandSuccess = await this.expandPathToTarget(pathKeys, targetKey, maxRetries);

      if (!expandSuccess) {
        return false;
      }

      await this.$nextTick();
      const finalNode = this.$refs.tree.getNode(targetKey);
      if (finalNode && finalNode.visible) {
        this.$refs.tree.scrollTo(targetKey, 'center');
        this.handleSetSelected(targetKey);
        return true;
      } else {
        return false;
      }
    },

    /**
     * Extract path arrays from key
     * @param {string} Key Full Nodekey
     * @returns {Array} Paths Group
     */
    extractPathKeys(key) {
      const parts = key.split('.');
      const pathKeys = [];

      for (let i = 1; i <= parts.length; i++) {
        const partialKey = parts.slice(0, i).join('.');
        pathKeys.push(partialKey);
      }

      return pathKeys;
    },

    /**
     * Recursive Expand Path to Target Node
     * @param {Array} Paths to pathkeys Group
     * @param {string} We've got a target.
     * @param {number} maxRetries Maximum number of retries
     * @returns {bolean} Success
     */
    async expandPathToTarget(pathKeys, targetKey, maxRetries) {
      const expandPromises = [];

      for (let i = 0; i < pathKeys.length - 1; i++) {
        const currentKey = pathKeys[i];
        const nextKey = pathKeys[i + 1];

        const currentNode = this.$refs.tree.getNode(currentKey);
        if (!currentNode) {
          return false;
        }

        if (!currentNode.expanded) {
          expandPromises.push(this.expandNodeAndWait(currentKey, maxRetries));
        }
      }

      // Waiting for all operations to be completed
      if (expandPromises.length > 0) {
        const results = await Promise.all(expandPromises);
        // Check if any of the operations failed
        if (results.some((result) => !result)) {
          return false;
        }
      }

      // Waiting for DOM update
      await this.$nextTick();
      return true;
    },

    /**
     * Expand nodes and wait for loading to complete
     * @param {string} keykey
     * @param {number} maxRetries Maximum number of retries
     * @returns {bolean} Success
     */
    async expandNodeAndWait(key, maxRetries) {
      this.$refs.tree.setExpand(key, true);

      // Use recursive to avoid wait in cycle
      const waitForNodeLoad = async (retryCount = 0) => {
        if (retryCount >= maxRetries) {
          return false;
        }

        await new Promise((resolve) => setTimeout(resolve, 200));

        const node = this.$refs.tree.getNode(key);
        if (node && node.expanded && node.children && node.children.length > 0) {
          return true;
        }

        // Recursive call to increase the number of retries
        return waitForNodeLoad(retryCount + 1);
      };

      return waitForNodeLoad();
    },

    handleScrollTo(key) {
      this.$refs.tree.setExpand(key, true);
      this.$refs.tree.scrollTo(key, 'center');
      this.handleSetSelected(key);
    },
    handleSwitchHide() {
      if (this.sidebarAnimating) {
        return;
      }

      this.sidebarAnimating = true;

      if (this.hide) {
        this.hide = false;
        this.sidebarOpening = true;
        this.saveHideState(false);
        this.$nextTick(() => {
          window.requestAnimationFrame(() => {
            const targetWidth = this.preDataSourceWidth || 250;
            this.dataSourceWidth = targetWidth;
            this.$el.style.setProperty('width', `${targetWidth}px`, 'important');
            window.setTimeout(() => {
              this.sidebarOpening = false;
              this.sidebarAnimating = false;
            }, this.getSidebarAnimationDuration());
          });
        });
        return;
      }

      const currentWidth = this.$el.getBoundingClientRect().width;
      if (currentWidth > 0) {
        this.preDataSourceWidth = currentWidth;
        this.dataSourceWidth = currentWidth;
      }

      this.sidebarClosing = true;
      this.$emit('sidebar-state-change', true);
      this.saveHideState(true);
      this.$nextTick(() => {
        window.requestAnimationFrame(() => {
          this.dataSourceWidth = 0;
          this.$el.style.setProperty('width', '0px', 'important');
          window.setTimeout(() => {
            this.hide = true;
            this.sidebarClosing = false;
            this.sidebarAnimating = false;
          }, this.getSidebarAnimationDuration());
        });
      });
    },
    handleShowAddDsModal() {
      this.showAddDsModal = true;
    },
    async handleAddDs() {
      await this.$refs.addDatasource.handleAddPersonalDataSource();
    },
    async handleTestDs() {
      await this.$refs.addDatasource.handleAddPersonalDataSource(true);
    },
    handleCloseAddDsModal() {
      this.showAddDsModal = false;
    },
    //
    handleNodeClick(node) {
      this.selectedNode = node;
      this.$refs.tree.setSelected(node.key, true);
    },
    buildDataSourceCopyInfo(node) {
      const instance = node.INSTANCE || {};
      const attr = instance.attr || {};
      const rawId = instance.id;
      const numericId = Number(rawId);
      let id = rawId;
      if (rawId !== undefined && rawId !== null && rawId !== '' && Number.isFinite(numericId)) {
        id = numericId;
      }
      return JSON.stringify(
        {
          id,
          description: node.title || instance.name || '',
          address: attr.dsHost || ''
        },
        null,
        2
      );
    },
    onContextmenu(event) {
      if (!this.selectedNode) {
        return;
      }
      const menuList = this.getBrowserMenus(
        this.selectedNode && this.selectedNode.nodeType === NODE_TYPE.ENV ? null : this.selectedNode.INSTANCE.attr.dsType,
        this.selectedNode.nodeType
      );
      if (menuList || this.selectedNode.nodeType === NODE_TYPE.INSTANCE) {
        const items = [];
        const node = this.selectedNode;
        const connection = node.INSTANCE && this.getWorkspaceConnection(node.INSTANCE.id);
        if (node.nodeType === NODE_TYPE.INSTANCE) {
          items.push(
            {
              label: this.$t('sql-connection-open'),
              icon: <LinkOutlined style={{ fontSize: '16px' }} />,
              disabled: connection.busy || connection.status === 'connected',
              onClick: () => this.handleWorkspaceConnection('open', node)
            },
            {
              label: this.$t('sql-connection-disconnect'),
              icon: <DisconnectOutlined style={{ fontSize: '16px' }} />,
              disabled: connection.busy || !connection.wasConnected || connection.status === 'disconnected',
              onClick: () => this.handleWorkspaceConnection('disconnect', node)
            },
            {
              label: this.$t('sql-connection-reconnect'),
              icon: <ReloadOutlined style={{ fontSize: '16px' }} />,
              disabled: connection.busy || !connection.wasConnected,
              divided: true,
              onClick: () => this.handleWorkspaceConnection('reconnect', node)
            }
          );
        }
        (menuList || []).forEach((menu, menuIndex) => {
          if (menu.menuId !== 'MENU_SEPARATOR') {
            let svgIcon = `#icon-svg-${menu.menuId}`;
            if (menu.menuId === DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_COPY_DS_INFO) {
              svgIcon = '#icon-svg-MENU_BROWSE_COPY_NAME';
            }
            items.push({
              label: resolveBrowserMenuLabel(menu),
              disabled:
                connection?.busy ||
                (connection?.blocked && (menu.menuId.includes('REFRESH') || menu.menuId === DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CONSOLE)),
              svgProps: {
                class: 'svg-icon'
              },
              svgIcon,
              divided: menuList[menuIndex + 1] && menuList[menuIndex + 1].menuId === 'MENU_SEPARATOR',
              onClick: () => this.handleRightClickMenu(menu.menuId)
            });
          }
        });

        if (items.length) {
          ContextMenu.showContextMenu({
            x: event.x,
            y: event.y,
            theme: 'flat',
            items,
            customClass: 'sql-context-menu',
            zIndex: 1050,
            minWidth: 176
          });
        }
      }
    },
    async handleRightClickMenu(actionType) {
      appLogger.debug('handleRightClickMenu', actionType);
      this.actionType = actionType;
      const data = {
        actionType,
        callback: null,
        other: {
          targetType: '',
          targetName: '',
          targetNewName: '',
          options: {}
        }
      };

      switch (actionType) {
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CONSOLE:
          this.handleAddTab(TAB_TYPE.QUERY, this.selectedNode, { force: true });
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_COPY_NAME:
          this.copyText(this.selectedNode.title);
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_COPY_DS_INFO:
          this.copyText(this.buildDataSourceCopyInfo(this.selectedNode));
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_PERMISSIONS:
          this.browseApplyPermissions(this.selectedNode);
          break;
        default:
          break;
      }

      switch (actionType) {
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_REFRESH:
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_REFRESH:
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_REFRESH:
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_REFRESH:
          const callback = async () => {
            if (this.selectedNode.isLeaf) {
              if (this.selectedNode.key === this.currentTab?.node?.key) {
                this.currentTab.expandedKeys = [];
                const refreshCache = true;
                await this.listLeaf(refreshCache);
              }
            } else {
              this.expandedKeys = this.expandedKeys.filter((key) => key !== this.selectedNode.key && !key.startsWith(`${this.selectedNode.key}.`));
              this.saveExpandedKeys();
              const refreshCache = true;
              await this.listLevels(this.selectedNode, {}, null, null, refreshCache);
            }
          };
          const refreshCache = true;
          await this.detailLevels(this.selectedNode, callback, refreshCache);
          break;
        default:
          break;
      }

      switch (actionType) {
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_CREATE:
          await this.$router.push('/datasource');
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_RENAME:
          if (!this.dsDesc) {
            this.dsDesc = this.selectedNode.title;
            this.showEditDsDescModal = true;
          } else {
            const res = await this.$services.dmBrowseActionsInstanceRemark({
              data: {
                levels: this.browseGenLevelsData(this.selectedNode),
                remark: this.dsDesc
              }
            });

            if (res.success) {
              this.showEditDsDescModal = false;
              this.dsDesc = '';
              this.$message.success(this.$t('xiu-gai-shi-li-bei-zhu-cheng-gong'));
              const refreshCache = true;
              await this.detailLevels(this.selectedNode, () => {}, refreshCache);
            }
          }
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_INSTANCE_DROP:
          this.showDeleteInstanceModal = true;
          break;
        default:
          break;
      }

      switch (actionType) {
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_CREATE:
          if (!this.menuModal.name) {
            this.menuModal.show = true;
            this.menuModal.showNameInput = true;
            this.menuModal.title = this.$t('xin-jian-shu-ju-ku');
            this.menuModal.content = this.selectedNode.nodeType === NODE_TYPE.CATALOG ? this.selectedNode._parent.popTip : this.selectedNode.popTip;
          } else {
            data.other.targetName = this.menuModal.name;
            data.other.targetType = NODE_TYPE.CATALOG;
            data.other.options = this.menuModal.options;
            data.callback = (permission, danger, sql, genActionData) => {
              this.menuModal.permission = permission;
              this.menuModal.danger = danger;
              this.menuModal.sql = sql;
              this.menuModal.actionData = genActionData;
            };
            await this.browseGenAction(
              data.actionType,
              this.browseGenLevelsData(
                this.selectedNode,
                this.selectedNode.nodeType === NODE_TYPE.CATALOG ? this.selectedNode._parent.levels : this.selectedNode.levels
              ),
              data.callback,
              data.other
            );
          }
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_DROP:
          data.other.targetName = this.selectedNode.title;
          data.other.targetType = NODE_TYPE.CATALOG;
          data.other.options = this.menuModal.options;
          data.callback = (permission, danger, sql, genActionData) => {
            this.menuModal.show = true;
            this.menuModal.permission = permission;
            this.menuModal.danger = danger;
            this.menuModal.sql = sql;
            this.menuModal.actionData = genActionData;
            this.menuModal.title = this.$t('que-ren');
            this.menuModal.name = this.selectedNode.title;
            this.menuModal.preName = this.selectedNode.title;
            this.menuModal.content = this.$t('que-ding-yao-shan-chu-thisselectednodepoptip-ma', [this.selectedNode.popTip]);
          };
          await this.browseGenAction(
            data.actionType,
            this.browseGenLevelsData(this.selectedNode, this.selectedNode._parent.levels),
            data.callback,
            data.other
          );
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_REFRESH:
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_CATALOG_RENAME:
          if (!this.menuModal.name) {
            this.menuModal.show = true;
            this.menuModal.name = this.selectedNode.title;
            this.menuModal.preName = this.selectedNode.title;
            this.menuModal.title = this.$t('zhong-ming-ming');
            this.menuModal.showNameInput = true;
            this.menuModal.content = this.$t('zhong-ming-ming-thisselectednodepoptip-wei', [this.selectedNode.popTip]);
          } else {
            data.other.targetName = this.selectedNode.title;
            data.other.targetNewName = this.menuModal.name;
            data.other.targetType = this.selectedNode.nodeType;
            data.other.options = this.menuModal.options;
            data.callback = (permission, danger, sql, genActionData) => {
              this.menuModal.permission = permission;
              this.menuModal.danger = danger;
              this.menuModal.sql = sql;
              this.menuModal.actionData = genActionData;
            };
            await this.browseGenAction(
              data.actionType,
              this.browseGenLevelsData(this.selectedNode, this.selectedNode._parent.levels),
              data.callback,
              data.other
            );
          }
          break;
        default:
          break;
      }

      switch (actionType) {
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_CREATE:
          if (!this.menuModal.name) {
            this.menuModal.show = true;
            this.menuModal.showNameInput = true;
            this.menuModal.title = this.$t('xin-jian-schema');
            this.menuModal.content = this.selectedNode.nodeType !== NODE_TYPE.SCHEMA ? this.selectedNode.popTip : this.selectedNode._parent.popTip;
          } else {
            data.other.targetName = this.menuModal.name;
            data.other.targetType = NODE_TYPE.SCHEMA;
            data.other.options = this.menuModal.options;
            data.callback = (permission, danger, sql, genActionData) => {
              this.menuModal.permission = permission;
              this.menuModal.danger = danger;
              this.menuModal.sql = sql;
              this.menuModal.actionData = genActionData;
            };
            await this.browseGenAction(
              data.actionType,
              this.browseGenLevelsData(
                this.selectedNode,
                this.selectedNode.nodeType !== NODE_TYPE.SCHEMA ? this.selectedNode.levels : this.selectedNode._parent.levels
              ),
              data.callback,
              data.other
            );
          }
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_TABLE_CREATE:
          this.handleAddTab(TAB_TYPE.STRUCT, this.selectedNode, {
            editorType: ACTION_TYPE.CREATE_TABLE
          });
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_RENAME:
          if (!this.menuModal.name) {
            this.menuModal.show = true;
            this.menuModal.title = this.$t('zhong-ming-ming');
            this.menuModal.name = this.selectedNode.title;
            this.menuModal.preName = this.selectedNode.title;
            this.menuModal.showNameInput = true;
            this.menuModal.content = this.$t('zhong-ming-ming-thisselectednodepoptip-wei', [this.selectedNode.popTip]);
          } else {
            data.other.targetName = this.selectedNode.title;
            data.other.targetNewName = this.menuModal.name;
            data.other.targetType = this.selectedNode.nodeType;
            data.other.options = this.menuModal.options;
            data.callback = (permission, danger, sql, genActionData) => {
              this.menuModal.permission = permission;
              this.menuModal.danger = danger;
              this.menuModal.sql = sql;
              this.menuModal.actionData = genActionData;
            };
            await this.browseGenAction(
              data.actionType,
              this.browseGenLevelsData(this.selectedNode, this.selectedNode._parent.levels),
              data.callback,
              data.other
            );
          }
          break;
        case DS_RIGHT_CLICK_MENU_ITEM.MENU_BROWSE_SCHEMA_DROP:
          data.other.targetName = this.selectedNode.title;
          data.other.targetType = this.selectedNode.nodeType;
          data.other.options = this.menuModal.options;
          data.callback = (permission, danger, sql, genActionData) => {
            this.menuModal.show = true;
            this.menuModal.permission = permission;
            this.menuModal.danger = danger;
            this.menuModal.sql = sql;
            this.menuModal.actionData = genActionData;
            this.menuModal.title = this.$t('que-ren');
            this.menuModal.name = this.selectedNode.title;
            this.menuModal.preName = this.selectedNode.title;
            this.menuModal.content = this.$t('que-ding-yao-shan-chu-thisselectednodepoptip-ma', [this.selectedNode.popTip]);
          };
          await this.browseGenAction(
            data.actionType,
            this.browseGenLevelsData(this.selectedNode, this.selectedNode._parent.levels),
            data.callback,
            data.other
          );
          break;
        default:
          break;
      }
    }
  }
};
</script>

<template>
  <div
    class="data-source-container"
    :class="{
      'data-source-container--collapsed': hide,
      'data-source-container--animating': sidebarAnimating,
      'data-source-container--closing': sidebarClosing,
      'data-source-container--opening': sidebarOpening
    }"
    :style="{
      width: `${dataSourceWidth}px`,
      '--data-source-content-width': `${preDataSourceWidth || 250}px`
    }"
  >
    <div class="tree-resize" v-show="!hide" />
    <div v-show="!hide" class="data-source-panel-body">
      <div class="data-source-filter">
        <!--      <Icon type="md-add" style="margin-right: 5px;" @click="handleShowAddDsModal" v-if="isDesktop"/>-->
        <a-input
          v-model:value="searchKey"
          class="filter-input"
          size="small"
          allow-clear
          ref="compactSearchInput"
          :placeholder="$t('object-browser-search-datasource-placeholder')"
          @change="handleSearch"
          @pressEnter="handleSearch"
        >
          <template #prefix>
            <SearchOutlined class="data-source-search-icon" />
          </template>
        </a-input>
        <button
          type="button"
          class="data-source-toolbar-button compact-search-button"
          :aria-label="$t('object-browser-search-datasource-placeholder')"
          :title="$t('object-browser-search-datasource-placeholder')"
          @click="handleExpandCompactSearch"
        >
          <SearchOutlined aria-hidden="true" />
        </button>
        <button
          type="button"
          class="data-source-toolbar-button"
          :aria-label="$t('sql-locate-current-datasource')"
          :title="$t('sql-locate-current-datasource')"
          @click="handleFocus"
        >
          <cc-svg-icon :size="16" name="focus" :color="`${isDark ? '#fff' : '#000'}`" />
        </button>
        <button
          type="button"
          class="data-source-toolbar-button"
          :disabled="loading"
          :aria-label="$t('shua-xin')"
          :title="$t('shua-xin')"
          @click="handleRefreshTree"
        >
          <cc-svg-icon name="refresh" :size="16" :color="`${isDark ? '#fff' : '#000'}`" />
        </button>
        <button
          type="button"
          class="data-source-toolbar-button data-source-sidebar-toggle"
          :aria-label="$t('sql-collapse-datasource-sidebar')"
          :title="$t('sql-collapse-datasource-sidebar')"
          @click="handleSwitchHide"
        >
          <DoubleLeftOutlined aria-hidden="true" />
        </button>
      </div>
      <div class="datasource-tree" :aria-busy="loading" @contextmenu.prevent.stop="onContextmenu">
        <SqlLoadingSkeleton v-if="loading && !treeData.length" />
        <Transition name="sql-content-reveal">
          <v-tree
            v-show="!loading || treeData.length"
            emptyText=" "
            ref="tree"
            keyField="key"
            :load="handleExpandLoadNode"
            :render="renderNode"
            :expand-on-filter="false"
            :expanded-keys="expandedKeys"
            @node-right-click="handleNodeRightClick"
            @node-dblclick="handleDblClick"
            @expand="handleTreeExpand"
            :nodeIndent="10"
            :renderNodeAmount="200"
            @click="handleNodeClick"
          ></v-tree>
        </Transition>
      </div>
    </div>
    <CCModal :title="menuModal.title" v-model="menuModal.show" :mask-closable="false" :closable="false" :keyboard="false">
      <div style="margin-bottom: 5px; font-weight: bold">
        {{ menuModal.content }}
      </div>
      <a-collapse :bordered="false" size="small" style="margin: 5px 0" v-model="menuModal.collapseKey" :destroyInactivePanel="true">
        <a-collapse-panel :header="$t('gao-ji-pei-zhi')" key="options">
          <div v-for="setting in advancedSetting" :key="setting.value">
            <a-checkbox :value="menuModal.options[setting.value]" @change="handleMenuOptionChange(setting.value, $event)">
              {{ setting.label }}
            </a-checkbox>
          </div>
        </a-collapse-panel>
      </a-collapse>
      <div style="display: flex" v-if="menuModal.showNameInput">
        <a-input :value="menuModal.name" :placeholder="$t('qing-shu-ru-xin-de-ming-zi')" @change="handleMenuNameChange" allow-clear />
      </div>
      <div style="margin-top: 5px; font-weight: bold" v-if="menuModal.sql">{{ $t('sql-yu-ju') }}:</div>
      <div style="width: 100%; border: 1px solid #ccc; padding: 3px 10px" v-if="menuModal.sql">
        <pre>{{ menuModal.sql }}</pre>
      </div>
      <template #footer>
        <a-button type="primary" @click="handleRightClickMenu(actionType)" v-if="!menuModal.sql" :disabled="!menuModal.name">
          {{ $t('sheng-cheng-sql-yu-ju') }}
        </a-button>
        <a-button
          v-if="menuModal.permission && menuModal.sql"
          type="primary"
          :danger="menuModal.danger"
          @click="handleDoAction"
          :loading="doActionLoading"
        >
          {{ $t('li-ji-zhi-hang') }}
        </a-button>
        <a-button
          v-if="!menuModal.permission && menuModal.sql"
          @click="
            rawSqlToSubmit = menuModal.sql;
            ticketData.ticketTitle = `${$t('gong-dan')}${new Date().getTime()}`;
            ticketData.description = '';
            showTicketModal = true;
          "
        >
          {{ $t('ti-jiao-gong-dan') }}
        </a-button>
        <a-button @click="handleCloseModal">{{ $t('guan-bi') }}</a-button>
      </template>
    </CCModal>
    <CCModal
      v-model="showEditDsDescModal"
      :mask-closable="false"
      :closable="false"
      :keyboard="false"
      :title="$t('xiu-gai-shi-li-bei-zhu')"
      v-if="showEditDsDescModal"
    >
      <div style="margin-bottom: 5px; font-weight: bold">
        {{ $t('xiu-gai-selectednodepoptip-de-bei-zhu-selectednodetitle-wei', [selectedNode.popTip, selectedNode.title]) }}
      </div>
      <a-input v-model:value="dsDesc" :placeholder="$t('qing-shu-ru-xin-de-bei-zhu')" allow-clear />
      <template #footer>
        <a-button @click="handleRightClickMenu(actionType)">{{ $t('xiu-gai') }}</a-button>
        <a-button @click="handleCloseModal">{{ $t('guan-bi') }}</a-button>
      </template>
    </CCModal>
    <CCModal
      v-model="showDeleteInstanceModal"
      :mask-closable="false"
      :closable="false"
      :keyboard="false"
      :title="$t('shan-chu-shi-li')"
      v-if="showDeleteInstanceModal"
    >
      <div style="margin-bottom: 5px; font-weight: bold">{{ $t('que-ding-yao-shan-chu-selectednodepoptip-ma', [selectedNode.popTip]) }}?</div>
      <template #footer>
        <a-button @click="handleDeleteInstance(actionType)" type="danger">
          {{ $t('shan-chu') }}
        </a-button>
        <a-button @click="handleCloseModal">{{ $t('guan-bi') }}</a-button>
      </template>
    </CCModal>
    <CCModal v-model="showAddDsModal" :width="1000" :title="$t('xin-zeng-shu-ju-yuan')">
      <div style="height: 500px; overflow: auto">
        <add-data-source
          :is-modal="true"
          ref="addDatasource"
          :handle-close-add-ds-modal="handleCloseAddDsModal"
          :handle-set-test-ds-msgContent="handleSetTestDsMsg"
          v-if="showAddDsModal"
        />
      </div>
      <template #footer>
        <div style="display: flex; justify-content: space-between">
          <div style="display: flex; align-items: center">
            <Button type="primary" @click="handleTestDs">{{ $t('ce-shi-lian-jie') }}</Button>
            <div style="display: flex; margin-left: 5px; align-items: center" v-if="testDsMsg">
              <Icon type="ios-checkmark-circle" v-if="testDsMsg === $t('ce-shi-lian-jie-cheng-gong')" size="20" color="green" />
              <Icon type="ios-close-circle" v-else size="20" color="red" />
              <div style="margin-left: 5px">{{ testDsMsg }}</div>
            </div>
          </div>
          <div>
            <Button type="primary" @click="handleAddDs">{{ $t('xin-zeng-shu-ju-yuan') }}</Button>
            <Button @click="handleCloseModal">{{ $t('guan-bi') }}</Button>
          </div>
        </div>
      </template>
    </CCModal>
    <CCModal v-model="showTicketModal" :title="$t('ti-jiao-gong-dan')" @on-cancel="showTicketModal = false">
      <a-form :model="ticketData" :rules="ticketRuleValidate" ref="ticketContent">
        <a-form-item :label="$t('biao-ti')" prop="ticketTitle">
          <Input v-model="ticketData.ticketTitle" />
        </a-form-item>
        <a-form-item :label="$t('xu-qiu-miao-shu')" prop="description">
          <Input type="textarea" v-model="ticketData.description" :rows="4" />
        </a-form-item>
      </a-form>
      <template #footer>
        <Button type="text" @click="showTicketModal = false">{{ $t('qu-xiao') }}</Button>
        <Button type="primary" :loading="ticketSubmitting" @click="submitTicket">{{ $t('que-ding') }}</Button>
      </template>
    </CCModal>
  </div>
</template>

<style scoped lang="less">
.workspace-connection-spinner {
  animation: workspace-connection-spin 1s linear infinite;
}
@keyframes workspace-connection-spin {
  to {
    transform: rotate(360deg);
  }
}

:deep(.ctree-tree-node__title) {
  padding-left: 0;
  margin-left: 0;
}

.data-source-container {
  container-type: inline-size;
  background: var(--bg-secondary);
  height: 100%;
  float: left;
  display: flex;
  flex-direction: column;
  position: relative;
  overflow: visible;
  flex-shrink: 0;
  border-right: 1px solid var(--border-primary);

  &.data-source-container--collapsed {
    z-index: 2;
    border-right: 0;
  }

  &.data-source-container--animating {
    transition: width 0.26s cubic-bezier(0.4, 0, 0.2, 1);
    overflow: hidden;

    .data-source-panel-body {
      width: var(--data-source-content-width);
      min-width: var(--data-source-content-width);
    }
  }

  &.data-source-container--closing {
    .data-source-panel-body {
      animation: data-source-panel-conceal 0.16s ease-out both;
      pointer-events: none;
    }
  }

  &.data-source-container--opening {
    .data-source-panel-body {
      animation: data-source-panel-reveal 0.26s cubic-bezier(0.4, 0, 0.2, 1) both;
      pointer-events: none;
    }
  }

  &.data-source-container--resizing {
    transition: none !important;
  }

  .data-source-panel-body {
    display: flex;
    flex: 1;
    flex-direction: column;
    min-height: 0;
    overflow: hidden;
    opacity: 1;
  }

  .data-source-filter {
    gap: 4px;

    .filter-input {
      margin-right: 0;

      :deep(.ant-input-prefix) {
        color: var(--text-primary);
      }
    }

    .data-source-search-icon {
      :deep(svg) {
        width: 16px;
        height: 16px;
        color: var(--text-primary);
      }
    }
  }

  .tree-resize {
    height: 100%;
    width: 6px;
    background: rgba(0, 0, 0, 0);
    //background: red;
    position: absolute;
    right: -3px;
    cursor: col-resize;
    z-index: 9;
  }

  .datasource-tree {
    padding: 2px 0 0 4px;
    flex: 1;
    min-height: 0;
    overflow: hidden;
    display: flex;
    flex-direction: column;

    :deep(.ctree-tree__wrapper),
    :deep(.vtree-tree__wrapper) {
      flex: 1;
      min-height: 0;
    }

    :deep(.node) {
      display: flex;
      align-items: center;
      min-width: 0;
      overflow: hidden;
    }
  }

  .data-source-toolbar-button {
    display: flex;
    width: 32px;
    height: 32px;
    flex: 0 0 32px;
    align-items: center;
    justify-content: center;
    padding: 0;
    border: 0;
    border-radius: 4px;
    background: transparent;
    color: var(--text-tertiary);
    cursor: pointer;
    transition:
      color 0.2s ease,
      background-color 0.2s ease,
      box-shadow 0.2s ease;
    font-size: 16px;

    &:hover,
    &:focus-visible {
      color: var(--text-primary);
      background: var(--bg-hover);
      box-shadow: var(--shadow-sm);
    }

    &:focus-visible {
      outline: 1px solid var(--primary-color);
      outline-offset: 1px;
    }
  }

  .compact-search-button {
    display: none;
    color: var(--text-primary);

    :deep(svg) {
      width: 16px;
      height: 16px;
      color: var(--text-primary);
    }
  }
}

@container (max-width: 150px) {
  .data-source-container:not(.data-source-container--animating) .data-source-filter {
    gap: 3px;
    padding: 4px !important;

    .filter-input {
      display: none;
    }

    .compact-search-button {
      display: inline-flex;
    }
  }
}

@keyframes data-source-panel-conceal {
  from {
    opacity: 1;
    transform: translateX(0);
  }

  to {
    opacity: 0;
    transform: translateX(-6px);
  }
}

@keyframes data-source-panel-reveal {
  0%,
  20% {
    opacity: 0;
    transform: translateX(-6px);
  }

  100% {
    opacity: 1;
    transform: translateX(0);
  }
}

@media (prefers-reduced-motion: reduce) {
  .data-source-container {
    &.data-source-container--animating {
      transition: none;
    }

    &.data-source-container--closing,
    &.data-source-container--opening {
      .data-source-panel-body {
        animation: none;
      }
    }
  }
}

:deep(.ant-collapse-header) {
  padding: 5px 10px 5px 14px !important;
}

:deep(.ant-collapse-item) {
  border: none;
}

:deep(.ant-collapse-content-box) {
  padding: 8px 10px;
}

:deep(.highlight) {
  background: orange !important;
}

[data-theme='dark'] {
  .data-source-container {
    background: var(--bg-primary);
  }
}
[data-theme='dark'] .data-source-toolbar-button :deep(svg) {
  filter: brightness(0) invert(1);
}
</style>
