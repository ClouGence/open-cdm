<template>
  <div class="role-resource-tree">
    <div ref="body" class="role-resource-tree__body" role="tree" :aria-label="$t('zi-yuan-pei-zhi')" @scroll.passive="onScroll">
      <!-- 搜索时还在去各个数据源查没展开的内容 -->
      <div v-if="searching" class="role-resource-tree__searching">
        <span class="role-resource-tree__loading" aria-hidden="true"></span>
      </div>
      <p v-if="selectedEmpty" class="role-resource-tree__notice role-resource-tree__notice--empty">
        {{ $t('zan-wu-shu-ju') }}
      </p>

      <!-- 一个库可能有上万张表，只渲染视口里看得见的那几行，其余用高度撑开 -->
      <div class="role-resource-tree__list" :style="{ height: `${listHeight}px` }">
        <div :style="{ transform: `translateY(${visibleRows.start * rowHeight}px)` }">
          <template v-for="row in visibleRows.list" :key="row.node.key">
            <div
              class="role-resource-tree__row"
              :style="{ paddingLeft: `${row.depth * 20}px` }"
              role="treeitem"
              :aria-expanded="row.node.canExpand ? row.open : undefined"
            >
              <button
                type="button"
                class="role-resource-tree__switcher"
                :class="{ 'is-empty': !row.node.canExpand, 'is-open': row.open }"
                :disabled="!row.node.canExpand || row.node.loading"
                @click="toggleExpand(row.node)"
              >
                <svg width="10" height="10" viewBox="0 0 10 10" fill="currentColor" aria-hidden="true">
                  <path d="M3 1.5 8 5 3 8.5z" />
                </svg>
              </button>

              <a-checkbox
                class="role-resource-tree__checkbox"
                :checked="row.node.state === 1"
                :indeterminate="row.node.state === 2"
                :disabled="disabled"
                :aria-label="row.title"
                @change="onCheck(row.node)"
              />

              <cc-svg-icon v-if="row.icon === 'ENV'" name="ENV" class="role-resource-tree__icon" />
              <CustomIcon v-else-if="row.icon" :type="row.icon" right-margin="5px" />

              <span class="role-resource-tree__name" :title="row.title">{{ row.title }}</span>
              <!-- 这一层没加载出来：和数据查询的树一样，在名称后面标一个红叉；点箭头或红叉都会重新加载 -->
              <Tooltip v-if="row.node.loadFailed" placement="right" :content="$t('zi-yuan-shu-jia-zai-shi-bai')" transfer>
                <Icon class="role-resource-tree__failed" type="ios-close-circle-outline" size="14" @click="toggleExpand(row.node)" />
              </Tooltip>
              <span v-if="row.node.loading" class="role-resource-tree__loading" aria-hidden="true"></span>
            </div>
          </template>
        </div>
      </div>
    </div>
  </div>
</template>

<script>
import { mapState } from 'vuex';
import appLogger from '@/utils/logger';
import { getRequestLevels, getNextElementType, getNodeDisplayText, getNodeType, isSupportedAuthElementType } from '../subaccount/auth/utils';

const ROOT_KEY = 'all';
// 每一行的高度固定，虚拟滚动按它算
const ROW_HEIGHT = 34;
// 视口上下各多渲染几行，滚动时不露出空白
const OVERSCAN_ROWS = 6;
// 搜索时输入停顿这么久再去各个数据源查，避免每敲一个字都查一遍
const SEARCH_DEBOUNCE_MS = 500;
// 搜索时同时查几个数据源。每个数据源要连到业务库，不能一次全放开
const SEARCH_CONCURRENCY = 3;
// 回显一条记录的三种结果
const REVEAL_OK = 'ok';
// 路径上有一层没加载出来，等重试成功后继续
const REVEAL_FAILED = 'failed';
// 路径上的名称在树里确实没有，可能已经改名或删除
const REVEAL_MISSING = 'missing';
// 这些对象类型的节点本身就是可以申请权限的对象，下面不再有层级
const LEAF_TYPES = ['TABLE', 'TOPIC', 'TIMESERIES'];
const CATALOG_TYPES = ['CATALOG', 'EXTERNAL_CATALOG'];

// 树节点。levels 是从环境到当前节点的编号链，pathNames 是从数据源往下的名称，和申请权限时提交的路径一致
function createNode(item, parent) {
  const levels = parent.levels.concat(item.objId);
  const node = {
    key: '',
    objId: item.objId,
    objName: item.objName,
    objDesc: item.objDesc,
    objType: item.objType,
    objAttr: item.objAttr || {},
    levels,
    pathNames: [],
    parent,
    children: [],
    loaded: false,
    canExpand: false,
    expanded: false,
    loading: false,
    loadFailed: false,
    loadingPromise: null,
    // 0 未勾选，1 已勾选，2 下级只勾了一部分
    state: 0
  };
  node.pathNames = getRequestLevels(node).slice(2);
  // 搜索按节点显示的文字匹配。树可能有几万个节点，所以创建时就算好
  node.searchText = getNodeDisplayText(node).toLowerCase();
  // 在搜索结果里用户点箭头之后的展开状态，没点过是 null，由 searchShownChildren 按默认规则决定。
  // 和节点平时的展开状态分开记，清空关键字后树恢复成原来的样子
  node.searchOpen = null;
  // 名称里可能有空格等各种字符，所以用整段名称列表来唯一确定一个节点
  node.key = `ds-${node.levels[1]}-${JSON.stringify(node.pathNames)}`;
  if (parent.isRoot) {
    node.key = `env-${node.objId}`;
  }
  return node;
}

function entrySignature(entry) {
  const path = entry.path || [];
  return [entry.all ? 1 : 0, entry.envId ?? '', entry.dsId ?? ''].concat(path).join('/');
}

export default {
  name: 'RoleResourceTree',
  props: {
    // 已保存的资源配置，每一项是 { all }、{ envId } 或 { dsId, path }
    modelValue: {
      type: Array,
      default: () => []
    },
    disabled: {
      type: Boolean,
      default: false
    },
    // 只看已选：只显示勾上的节点和它们通往“全部”的上级
    onlyShowSelected: {
      type: Boolean,
      default: false
    },
    // 搜索关键字。为空时是正常的树；有值时只显示名称包含关键字的节点和它们的上级
    keyword: {
      type: String,
      default: ''
    }
  },
  emits: ['update:modelValue'],
  data() {
    return {
      root: {
        key: ROOT_KEY,
        isRoot: true,
        levels: [],
        children: [],
        loaded: false,
        canExpand: true,
        expanded: true,
        loading: false,
        loadFailed: false,
        state: 0,
        searchOpen: null
      },
      // 已勾选的节点。只记最上层的勾选，被它包含的下级不记
      checkedKeys: new Set(),
      // 已保存、但路径上有一层没加载出来所以还没回显的记录：{ entry, dsNode }
      pendingPaths: [],
      // 已保存、但因为所在环境没加载出来而还没找到数据源的记录
      pendingDatasources: [],
      // 最上面的环境列表没加载出来时，整份记录都等重试成功后再回显
      rootPending: false,
      // 当前正在回显的那份记录
      appliedEntries: [],
      // 这次回显里有记录对应的节点已经不存在，回显完要把它们从配置里去掉
      staleDropped: false,
      authTreeDefCache: {},
      rowHeight: ROW_HEIGHT,
      scrollTop: 0,
      viewportHeight: 0,
      resizeObserver: null,
      searchTimer: null,
      // 每次关键字变化加一，还在进行的搜索发现编号变了就停下
      searchSeq: 0,
      searching: false
    };
  },
  computed: {
    ...mapState(['dmGlobalSetting']),
    searchKeyword() {
      return (this.keyword || '').trim().toLowerCase();
    },
    // 搜索结果里的节点：名称包含关键字的节点，以及它们通往“全部”的上级
    searchMatch() {
      const inResult = new Set();
      if (this.searchKeyword) {
        const keyword = this.searchKeyword;
        const visit = (node) => {
          let inResultSelf = node.isRoot || this.searchRowMatched(node, keyword);
          node.children.forEach((child) => {
            if (visit(child)) {
              inResultSelf = true;
            }
          });
          if (inResultSelf) {
            inResult.add(node);
          }
          return inResultSelf;
        };
        visit(this.root);
      }
      return inResult;
    },
    rows() {
      const list = [];
      if (this.searchKeyword) {
        this.collectSearchRows(list);
        return list;
      }
      const walk = (node, depth) => {
        const open = this.childrenVisible(node);
        list.push({ node, depth, title: this.titleOf(node), icon: this.iconOf(node), open });
        if (!open) {
          return;
        }
        node.children.forEach((child) => {
          // 只看已选时，没勾的节点直接跳过
          if (this.onlyShowSelected && child.state === 0) {
            return;
          }
          walk(child, depth + 1);
        });
      };
      walk(this.root, 0);
      return list;
    },
    // 只看已选时没有任何勾选，树里就只剩“全部”一行
    selectedEmpty() {
      return this.onlyShowSelected && this.root.state === 0;
    },
    // 虚拟滚动：只取视口里看得见的那一段行
    visibleRows() {
      const first = Math.max(0, Math.floor(this.scrollTop / ROW_HEIGHT) - OVERSCAN_ROWS);
      const count = Math.ceil(this.viewportHeight / ROW_HEIGHT) + OVERSCAN_ROWS * 2;
      return { start: first, list: this.rows.slice(first, first + count) };
    },
    listHeight() {
      return this.rows.length * ROW_HEIGHT;
    }
  },
  watch: {
    modelValue: {
      immediate: true,
      handler(entries) {
        this.applyEntries(entries);
      }
    },
    keyword: {
      immediate: true,
      handler() {
        this.onKeywordChange();
      }
    }
  },
  mounted() {
    // 容器大小变了（窗口缩放、切换页签）要重新算视口里放得下几行
    this.resizeObserver = new ResizeObserver(() => {
      this.viewportHeight = this.$refs.body?.clientHeight || 0;
    });
    this.resizeObserver.observe(this.$refs.body);
    this.viewportHeight = this.$refs.body?.clientHeight || 0;
  },
  beforeUnmount() {
    this.resizeObserver?.disconnect();
    this.resizeObserver = null;
    clearTimeout(this.searchTimer);
    this.searchTimer = null;
  },
  methods: {
    onScroll(event) {
      this.scrollTop = event.target.scrollTop;
    },

    // 搜索时只显示名称包含关键字的节点，以及它们通往“全部”的上级。已经加载的节点马上按关键字过滤，
    // 还没加载的要等下面的搜索把各个数据源的内容查出来，所以结果会陆续出现
    collectSearchRows(list) {
      const walk = (node, depth) => {
        const children = this.searchShownChildren(node);
        list.push({ node, depth, title: this.titleOf(node), icon: this.iconOf(node), open: children.length > 0 });
        children.forEach((child) => {
          walk(child, depth + 1);
        });
      };
      walk(this.root, 0);
    },

    // 搜索结果里一个节点下面显示哪些下级。
    // 没点过箭头时：下面有名称匹配的节点才展开，并且只显示这些匹配的下级；
    // 下面没有匹配的（比如搜到一个数据源，它下面的库名都不匹配）默认收起，点了箭头才显示它的全部下级，这样才能勾选它下面的内容
    searchShownChildren(node) {
      const matched = node.children.filter((child) => this.searchMatch.has(child));
      const open = node.searchOpen ?? matched.length > 0;
      if (!open) {
        return [];
      }
      if (matched.length) {
        return matched;
      }
      return node.children;
    },

    searchRowMatched(node, keyword) {
      if (!node.searchText.includes(keyword)) {
        return false;
      }
      if (this.onlyShowSelected && node.state !== 1) {
        return false;
      }
      return true;
    },

    onKeywordChange() {
      clearTimeout(this.searchTimer);
      this.searchSeq += 1;
      this.searching = false;
      if (this.$refs.body) {
        this.$refs.body.scrollTop = 0;
      }
      this.scrollTop = 0;
      // 换了关键字就是一次新的搜索，上次点箭头的状态不再保留
      this.resetSearchOpen(this.root);
      if (!this.searchKeyword) {
        return;
      }
      this.searchTimer = setTimeout(() => this.searchAll(this.searchSeq), SEARCH_DEBOUNCE_MS);
    },

    resetSearchOpen(node) {
      node.searchOpen = null;
      node.children.forEach((child) => this.resetSearchOpen(child));
    },

    isSearchOpen(node) {
      return this.searchShownChildren(node).length > 0;
    },

    // 树是点一层加载一层的，没展开的内容不在内存里。搜索时把每个数据源下面的内容全部加载出来，
    // 加载方式和手动展开完全一样（结果会进元数据缓存，搜过的地方在树里展开就不用再查）
    async searchAll(seq) {
      const loaded = await this.loadChildren(this.root);
      if (!loaded || seq !== this.searchSeq) {
        return;
      }

      this.searching = true;
      try {
        const queue = [];
        for (const env of this.root.children) {
          if (seq !== this.searchSeq) {
            return;
          }
          const envLoaded = await this.loadChildren(env);
          if (envLoaded) {
            queue.push(...env.children.filter((ds) => ds.canExpand));
          }
        }

        const worker = async () => {
          while (queue.length && seq === this.searchSeq) {
            await this.searchBranch(queue.shift(), seq);
          }
        };
        await Promise.all(Array.from({ length: Math.min(SEARCH_CONCURRENCY, queue.length) }, worker));
      } finally {
        if (seq === this.searchSeq) {
          this.searching = false;
        }
      }
    },

    // 把一个节点下面的每一层都加载出来。某一层加载失败就停在这一层，节点上会留下红叉
    async searchBranch(node, seq) {
      if (!node.canExpand || !(await this.loadChildren(node)) || seq !== this.searchSeq) {
        return;
      }
      for (const child of node.children) {
        await this.searchBranch(child, seq);
      }
    },

    async applyEntries(entries) {
      const signature = (entries || []).map(entrySignature).join('|');
      // 父组件回传的就是自己刚发出去的内容，不用再还原一遍
      if (signature === this.appliedSignature) {
        return;
      }
      this.appliedSignature = signature;
      this.appliedEntries = entries || [];
      this.pendingPaths = [];
      this.pendingDatasources = [];
      this.rootPending = false;
      this.checkedKeys = new Set();
      await this.restoreEntries(this.appliedEntries);
    },

    // 把已保存的记录还原成勾选
    async restoreEntries(entries) {
      if (!(await this.loadChildren(this.root))) {
        // 连环境列表都没加载出来，等“重试”成功后再整份还原
        this.rootPending = true;
        return;
      }

      const dsEntries = [];
      for (const entry of entries) {
        if (entry.all) {
          this.checkedKeys.add(ROOT_KEY);
        } else if (entry.envId != null) {
          const env = this.root.children.find((item) => item.objId === entry.envId);
          if (!env) {
            this.staleDropped = true;
            continue;
          }
          this.checkedKeys.add(env.key);
          // 整个环境被勾选时把它展开，让人直接看到下面的数据源都是勾上的
          env.expanded = true;
          await this.loadChildren(env);
        } else if (entry.dsId != null) {
          dsEntries.push(entry);
        } else {
          this.staleDropped = true;
        }
      }
      if (dsEntries.length) {
        await this.locateDatasources(dsEntries);
      }

      this.refreshStates();
      this.dropStaleEntries();
      this.scrollToCheckedRow();
    },

    // 回显完成后滚到第一个勾选的节点。配置多、树很长时，勾选的节点可能在很下面，不滚的话要自己往下找。
    // 只在打开角色回显时做；用户正在操作时不打断。
    scrollToCheckedRow() {
      const index = this.rows.findIndex((row) => row.node.state === 1);
      if (index < 0) {
        return;
      }
      // 上面留出几行，让人看得出这个节点挂在哪一层
      this.$refs.body.scrollTop = Math.max(0, (index - OVERSCAN_ROWS) * ROW_HEIGHT);
    },

    // 指向的数据源或表已经不存在了，这种配置没有用处：不提示，直接从配置里去掉
    dropStaleEntries() {
      if (this.staleDropped) {
        this.staleDropped = false;
        this.emitChange();
      }
    },

    // 数据源的记录不带环境（数据源换了环境也能找回来），所以逐个环境找
    async locateDatasources(dsEntries) {
      let envLoadFailed = false;
      const dsNodeById = new Map();
      for (const env of this.root.children) {
        if (!(await this.loadChildren(env))) {
          envLoadFailed = true;
          continue;
        }
        env.children.forEach((ds) => dsNodeById.set(ds.objId, ds));
      }

      for (const entry of dsEntries) {
        const dsNode = dsNodeById.get(entry.dsId);
        if (!dsNode) {
          // 有环境没加载出来时不能断定这个数据源不存在，先等着；都加载出来了还没有，就是已经不存在
          if (envLoadFailed) {
            this.pendingDatasources.push(entry);
          } else {
            this.staleDropped = true;
          }
          continue;
        }
        this.takeRevealResult(await this.reveal(dsNode, entry.path || []), entry, dsNode);
      }
    },

    // 回显的结果：等重试的记下来，稍后继续；节点已经不存在的记个数，稍后从配置里去掉
    takeRevealResult(result, entry, dsNode) {
      if (result === REVEAL_FAILED) {
        this.pendingPaths.push({ entry, dsNode });
      } else if (result === REVEAL_MISSING) {
        this.staleDropped = true;
      }
    },

    // 沿着名称路径逐层展开，找到节点并勾上
    async reveal(dsNode, names) {
      // 从环境到被勾选的节点一路展开，让回显的结果直接可见
      for (let current = dsNode; current && !current.isRoot; current = current.parent) {
        current.expanded = true;
      }
      let node = dsNode;
      for (const name of names) {
        if (!(await this.loadChildren(node))) {
          return REVEAL_FAILED;
        }
        node = node.children.find((child) => child.objName === name);
        if (!node) {
          return REVEAL_MISSING;
        }
        node.expanded = true;
      }
      this.checkedKeys.add(node.key);
      return REVEAL_OK;
    },

    // node 是否在这条路径上：从数据源往下的名称逐级对得上
    isOnPath(dsNode, names, node) {
      const chain = [];
      for (let current = node; current && current !== dsNode && !current.isRoot; current = current.parent) {
        chain.unshift(current.objName);
      }
      if (chain.length > names.length) {
        return false;
      }
      return chain.every((name, index) => name === names[index]);
    },

    // 某一层加载成功后，把因为这一层没加载出来而还没回显的记录继续回显
    async resumePending(node) {
      if (node.isRoot && this.rootPending) {
        this.rootPending = false;
        await this.restoreEntries(this.appliedEntries);
        return;
      }

      // 1. 路径正好经过这个节点的记录。先把它们取出来再处理，避免处理过程中被重复触发
      if (this.pendingPaths.length) {
        const waiting = this.pendingPaths;
        this.pendingPaths = [];
        for (const item of waiting) {
          if (!this.isOnPath(item.dsNode, item.entry.path || [], node)) {
            this.pendingPaths.push(item);
            continue;
          }
          this.takeRevealResult(await this.reveal(item.dsNode, item.entry.path || []), item.entry, item.dsNode);
        }
        this.refreshStates();
        this.dropStaleEntries();
      }

      // 2. 所在环境之前没加载出来、所以还没找到数据源的记录
      if (this.pendingDatasources.length && node.parent?.isRoot) {
        const waiting = this.pendingDatasources;
        this.pendingDatasources = [];
        let envLoadFailed = false;
        this.root.children.forEach((env) => {
          if (!env.loaded) {
            envLoadFailed = true;
          }
        });
        for (const entry of waiting) {
          const dsNode = node.children.find((ds) => ds.objId === entry.dsId);
          if (!dsNode) {
            if (envLoadFailed) {
              this.pendingDatasources.push(entry);
            } else {
              this.staleDropped = true;
            }
            continue;
          }
          this.takeRevealResult(await this.reveal(dsNode, entry.path || []), entry, dsNode);
        }
        this.refreshStates();
        this.dropStaleEntries();
      }
    },

    async toggleExpand(node) {
      if (!node.canExpand) {
        return;
      }
      if (this.searchKeyword) {
        await this.toggleSearchExpand(node);
        return;
      }
      // 上一次加载失败的节点现在是重试。重试成功后让它保持展开：
      // “全部”和回显时展开过的上级本来就是开着的，如果在这里做切换，加载完反而会收起来，把刚恢复的勾选藏住。
      if (node.loadFailed) {
        if (await this.loadChildren(node)) {
          node.expanded = true;
        }
        return;
      }
      // 加载失败时不切换：这个节点还没有下级，记成“已展开”没有意义
      if (await this.loadChildren(node)) {
        node.expanded = !node.expanded;
      }
    },

    // 搜索结果里的箭头：只改这一行在结果里显示哪些下级，不动节点平时的展开状态（清空关键字后树要恢复成原来的样子）。
    // 加载失败的节点点的是重试，重试成功后把它下面的内容接着搜完
    async toggleSearchExpand(node) {
      if (node.loadFailed) {
        if (await this.loadChildren(node)) {
          await this.searchBranch(node, this.searchSeq);
        }
        return;
      }
      node.searchOpen = !this.isSearchOpen(node);
    },

    // 返回这一层是否加载成功。加载失败时记下来，由“重试”重新加载
    async loadChildren(node) {
      if (node.loaded) {
        return true;
      }
      // 同一个节点同时只加载一次，后来的调用等这一次的结果
      if (!node.loadingPromise) {
        node.loading = true;
        node.loadingPromise = this.requestChildren(node).then(async (failed) => {
          node.loading = false;
          node.loadFailed = failed;
          node.loadingPromise = null;
          if (!failed) {
            node.loaded = true;
            this.refreshStates();
            // 之前因为这一层没加载出来而没回显的记录，现在继续回显
            await this.resumePending(node);
          }
          return !failed;
        });
      }
      return node.loadingPromise;
    },

    async requestChildren(node) {
      let res;
      try {
        res = await this.listChildren(node);
      } catch (error) {
        appLogger.error('Failed to load the role resource tree:', error);
        return true;
      }
      if (!res?.success || !Array.isArray(res.data)) {
        return true;
      }
      node.children = res.data.map((item) => createNode(item, node));
      // 下面确实没有内容的节点不再显示展开箭头，和申请权限的树一致
      if (!node.isRoot && !node.children.length) {
        node.canExpand = false;
      }
      for (const child of node.children) {
        child.canExpand = await this.canExpand(child);
      }
      return false;
    },

    // 和申请权限的树用同一套加载方式：环境、数据源和中间层级按层加载，最后一级下面的对象按类型加载
    async listChildren(node) {
      if (node.isRoot) {
        return this.$services.dmAuthListElementsOfLevel({ data: { authKind: 'DataSource', resPaths: [] } });
      }
      const levels = getRequestLevels(node);
      const isLastLevel = node.levels.length > 2 && !CATALOG_TYPES.includes(node.objType);
      if (isLastLevel) {
        const leafType = getNextElementType(node, this.dsTypeOf(node), this.dmGlobalSetting.dsSettingDef);
        return this.$services.dmAuthListElementOfLeaf({ data: { levels, leafType } });
      }
      return this.$services.dmAuthListElementsOfLevel({ data: { authKind: 'DataSource', resPaths: levels } });
    },

    // 节点下面有没有下一层，取决于所属数据源声明的层级，以及那一层有没有可申请的权限
    async canExpand(node) {
      const type = getNodeType(node);
      if (type === 'Env' || type === 'ENV') {
        return true;
      }
      if (LEAF_TYPES.includes(type)) {
        return false;
      }
      const dsType = this.dsTypeOf(node);
      const nextType = getNextElementType(node, dsType, this.dmGlobalSetting.dsSettingDef);
      if (!nextType || !isSupportedAuthElementType(nextType)) {
        return false;
      }
      return this.hasAuthTreeDef(dsType, nextType);
    },

    async hasAuthTreeDef(dsType, elementType) {
      const cacheKey = `${dsType}|${elementType}`;
      if (!(cacheKey in this.authTreeDefCache)) {
        this.authTreeDefCache[cacheKey] = this.$services.rdpAuthFetchAuthTreeDef({ data: { kind: 'DataSource', dsType, elementType } }).then(
          (res) => Array.isArray(res?.data) && res.data.length > 0,
          () => false
        );
      }
      return this.authTreeDefCache[cacheKey];
    },

    dsTypeOf(node) {
      let current = node;
      while (current && !current.isRoot) {
        if (current.objAttr.dsType) {
          return current.objAttr.dsType;
        }
        current = current.parent;
      }
      return '';
    },

    onCheck(node) {
      if (this.disabled) {
        return;
      }
      if (node.state === 1) {
        this.uncheckNode(node);
      } else {
        this.checkNode(node);
      }
      this.refreshStates();
      this.emitChange();
    },

    // 只记被勾的这个节点，被它包含的下级不记
    checkNode(node) {
      this.checkedKeys.add(node.key);
      this.forEachDescendant(node, (descendant) => this.checkedKeys.delete(descendant.key));
      this.mergeIntoAncestors(node.parent);
    },

    // 一个节点的下级全部勾上之后，改用这个节点本身来记。这时界面上它就是已勾选，按上级保存，
    // 和直接勾上级的效果一致：以后新增的下级也自动包含。
    mergeIntoAncestors(node) {
      while (node && node.children.length && node.children.every((child) => this.checkedKeys.has(child.key))) {
        node.children.forEach((child) => this.checkedKeys.delete(child.key));
        this.checkedKeys.add(node.key);
        node = node.parent;
      }
    },

    uncheckNode(node) {
      // 这个节点如果是跟着上级一起勾上的，上级要改成“除了它以外都勾上”
      const ancestors = [];
      for (let current = node.parent; current; current = current.parent) {
        ancestors.unshift(current);
      }
      const checkedAncestor = ancestors.find((item) => this.checkedKeys.has(item.key));
      if (checkedAncestor) {
        this.checkedKeys.delete(checkedAncestor.key);
        // 从那一级往下，直到这个节点的上一级：不在这条路径上的兄弟节点改成单独勾选
        for (let i = ancestors.indexOf(checkedAncestor); i < ancestors.length; i++) {
          const next = ancestors[i + 1] || node;
          ancestors[i].children.forEach((sibling) => {
            if (sibling !== next) {
              this.checkedKeys.add(sibling.key);
            }
          });
        }
      }
      this.checkedKeys.delete(node.key);
      this.forEachDescendant(node, (descendant) => this.checkedKeys.delete(descendant.key));
    },

    forEachDescendant(node, fn) {
      node.children.forEach((child) => {
        fn(child);
        this.forEachDescendant(child, fn);
      });
    },

    // 根据已勾选的节点算出每个节点的显示状态：自己被勾选、跟着上级勾选、或者下级全部勾上是已勾选，下级只勾了一部分是半选
    refreshStates() {
      const walk = (node, inherited) => {
        const on = inherited || this.checkedKeys.has(node.key);
        // 还没有下级可勾的节点，只看它自己
        let allChildrenOn = node.children.length > 0;
        let anyChildOn = false;
        node.children.forEach((child) => {
          const childState = walk(child, on);
          if (childState !== 1) {
            allChildrenOn = false;
          }
          if (childState !== 0) {
            anyChildOn = true;
          }
        });

        node.state = 0;
        if (on || allChildrenOn) {
          node.state = 1;
        } else if (anyChildOn) {
          node.state = 2;
        }
        return node.state;
      };
      walk(this.root, false);
    },

    emitChange() {
      const entries = [];
      if (this.checkedKeys.has(ROOT_KEY)) {
        entries.push({ all: true });
      } else {
        this.collectEntries(this.root, entries);
      }
      // 还没回显的记录要原样保留，不因为编辑了别的勾选而丢失（它们只是暂时没加载出来）
      const pending = this.pendingPaths.map((item) => item.entry).concat(this.pendingDatasources);
      const value = entries.concat(pending);
      this.appliedSignature = value.map(entrySignature).join('|');
      this.$emit('update:modelValue', value);
    },

    collectEntries(node, entries) {
      node.children.forEach((child) => {
        if (!this.checkedKeys.has(child.key)) {
          this.collectEntries(child, entries);
          return;
        }
        if (child.levels.length === 1) {
          entries.push({ envId: child.objId });
        } else {
          entries.push({ dsId: child.levels[1], path: child.pathNames });
        }
      });
    },

    // 这一行的下级要不要显示。只看已选时不改节点原来的展开状态，关掉开关就恢复成原来的样子。
    childrenVisible(node) {
      if (this.onlyShowSelected) {
        return node.children.some((child) => child.state !== 0);
      }
      return node.expanded && node.children.length > 0;
    },

    ariaChecked(node) {
      if (node.state === 1) {
        return 'true';
      }
      if (node.state === 2) {
        return 'mixed';
      }
      return 'false';
    },

    // 节点文字和申请权限的树一致：数据源显示“描述(地址)”
    titleOf(node) {
      if (node.isRoot) {
        return this.$t('quan-bu');
      }
      return getNodeDisplayText(node);
    },

    // 节点前面的图标，和申请权限的树用同一套：数据源用它所属类型的图标，其余按对象类型
    iconOf(node) {
      if (node.isRoot) {
        return '';
      }
      const type = getNodeType(node);
      if (type === 'Env' || type === 'ENV') {
        return 'ENV';
      }
      if (node.objAttr.dsType) {
        return `icon-v2-${node.objAttr.dsType}`;
      }
      if (['TABLE', 'TIMESERIES', 'TOPIC'].includes(type)) {
        return 'TABLE';
      }
      if (type === 'SCHEMA' || type === 'CATALOG') {
        return type;
      }
      return '';
    }
  }
};
</script>

<style lang="less" scoped>
// 树放在页面的带边框容器里，这个容器的高度是固定的。树必须和容器一样高（height: 100%），
// 多出来的内容才会由下面的滚动区自己滚动；否则树会按内容的实际高度往下长，超出容器的部分被裁掉。
.role-resource-tree {
  display: flex;
  height: 100%;
  flex-direction: column;
  min-height: 0;
}

.role-resource-tree__notice {
  margin: 0 0 8px;
  color: var(--text-secondary);
  font-size: 13px;
  line-height: 1.5;
}

.role-resource-tree__searching {
  display: flex;
  height: 34px;
  align-items: center;
  justify-content: center;
}

.role-resource-tree__list {
  position: relative;
}

// 树放在和“权限配置”同一个带边框的容器里，左边距和它对齐
.role-resource-tree__body {
  flex: 1;
  min-height: 0;
  padding: 17px 14px 17px 34px;
  overflow: auto;
}

.role-resource-tree__notice--empty {
  margin: 0;
  color: var(--text-tertiary);
}

.role-resource-tree__row {
  display: flex;
  align-items: center;
  // 行高固定，虚拟滚动按它计算
  height: 34px;
  padding-right: 8px;
  border-radius: 6px;

  &:hover {
    background: var(--bg-hover);
  }
}

.role-resource-tree__switcher {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  width: 20px;
  height: 20px;
  padding: 0;
  border: 0;
  border-radius: 4px;
  background: none;
  color: var(--text-secondary);
  cursor: pointer;

  svg {
    transition: transform 0.15s;
  }

  &.is-open svg {
    transform: rotate(90deg);
  }

  &.is-empty {
    visibility: hidden;
  }

  &:disabled {
    cursor: default;
  }
}

// 勾选框用的是和“权限配置”同一个组件，这里只做和它一样的两处调整：边距和圆角
.role-resource-tree__checkbox {
  margin: 5px 8px 0 0;
}

.role-resource-tree :deep(.ant-checkbox-inner) {
  border-radius: 4px;
}

// 已勾选的颜色跟随主题，和 styles/antdv.less 里对树的处理一致
.role-resource-tree :deep(.ant-checkbox-checked .ant-checkbox-inner) {
  background-color: var(--primary-color);
  border-color: var(--primary-color);
}

.role-resource-tree__name {
  margin-left: 0;
  line-height: 26px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.role-resource-tree__icon {
  flex: none;
  margin-right: 5px;
}

.role-resource-tree__loading {
  flex: none;
  width: 12px;
  height: 12px;
  margin-left: 8px;
  border: 2px solid var(--border-primary);
  border-top-color: var(--primary-color);
  border-radius: 50%;
  animation: role-resource-tree-spin 0.8s linear infinite;
}

// 加载失败的标记：和数据查询的树用同一个图标、同一个大小、同一个主题色
.role-resource-tree__failed {
  margin-left: 4px;
  color: var(--error-color);
  cursor: pointer;
}

@keyframes role-resource-tree-spin {
  to {
    transform: rotate(360deg);
  }
}
</style>
