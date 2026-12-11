<template>
  <div class="role-resource-tree">
    <div ref="body" class="role-resource-tree__body" role="tree" :aria-label="$t('zi-yuan-pei-zhi')" @scroll.passive="onScroll">
      <!-- Search is still querying the data sources for content that has not been expanded -->
      <div v-if="searching && !selectedEmpty" class="role-resource-tree__searching">
        <span class="role-resource-tree__loading" aria-hidden="true"></span>
      </div>
      <!-- Same empty state as "Permission configuration" when "Selected" only is on and nothing is checked -->
      <div v-if="selectedEmpty" class="role-resource-tree__empty">{{ $t('zan-wu-shu-ju') }}</div>

      <!-- A database can have tens of thousands of tables, so only the rows visible in the viewport are rendered and the rest are covered by height -->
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
              <!-- This level failed to load: like the tree on the query page, a red cross is shown after the name; clicking the arrow or the cross reloads -->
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
// Every row has a fixed height; virtual scrolling is calculated from it
const ROW_HEIGHT = 34;
// A few extra rows are rendered above and below the viewport so that no blank shows while scrolling
const OVERSCAN_ROWS = 6;
// Wait this long after the user stops typing before searching the data sources, so that it does not search on every keystroke
const SEARCH_DEBOUNCE_MS = 500;
// How many data sources are searched at the same time. Each one has to connect to a business database, so they cannot all run at once
const SEARCH_CONCURRENCY = 3;
// Three results of restoring one saved record
const REVEAL_OK = 'ok';
// One level on the path failed to load; continue after the retry succeeds
const REVEAL_FAILED = 'failed';
// A name on the path really is not in the tree; it may have been renamed or deleted
const REVEAL_MISSING = 'missing';
// Nodes of these object types are themselves what permissions are applied for; they have no level below
const LEAF_TYPES = ['TABLE', 'TOPIC', 'TIMESERIES'];
const CATALOG_TYPES = ['CATALOG', 'EXTERNAL_CATALOG'];

// Tree node. levels is the chain of ids from the environment to this node, pathNames is the names from the data source downwards, the same path that
// is submitted when applying for permissions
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
    // 0 unchecked, 1 checked, 2 some of the descendants are checked
    state: 0
  };
  node.pathNames = getRequestLevels(node).slice(2);
  // Search matches the text displayed for a node. The tree can have tens of thousands of nodes, so it is prepared when the node is created
  node.searchText = getNodeDisplayText(node).toLowerCase();
  // Expanded state in the search results after the user clicks the arrow; null until clicked, and searchShownChildren then follows the default rules.
  // It is kept separately from the normal expanded state, so the tree goes back to how it was when the keyword is cleared
  node.searchOpen = null;
  // Names can contain spaces and all kinds of characters, so the whole list of names is used to identify a node uniquely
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
    // Saved resource scope, each item is { all }, { envId } or { dsId, path }
    modelValue: {
      type: Array,
      default: () => []
    },
    disabled: {
      type: Boolean,
      default: false
    },
    // "Selected" only: show only the checked nodes and their parents on the way up to "All"
    onlyShowSelected: {
      type: Boolean,
      default: false
    },
    // Search keyword. When empty the tree is normal; when set, only the nodes whose name contains it and their parents are shown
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
      // Checked nodes. Only the top-most selection is recorded; descendants covered by it are not
      checkedKeys: new Set(),
      // Saved records that are not restored yet because one level on the path failed to load: { entry, dsNode }
      pendingPaths: [],
      // Saved records whose data source is not found yet because its environment failed to load
      pendingDatasources: [],
      // When the top-level environment list fails to load, the whole set of records waits for the retry before it is restored
      rootPending: false,
      // The set of records currently being restored
      appliedEntries: [],
      // Some records of this restore point to nodes that no longer exist; they are dropped from the scope when the restore is finished
      staleDropped: false,
      authTreeDefCache: {},
      rowHeight: ROW_HEIGHT,
      scrollTop: 0,
      viewportHeight: 0,
      resizeObserver: null,
      searchTimer: null,
      // Incremented on every keyword change; a search that is still running stops when it sees the number has changed
      searchSeq: 0,
      searching: false
    };
  },
  computed: {
    ...mapState(['dmGlobalSetting']),
    searchKeyword() {
      return (this.keyword || '').trim().toLowerCase();
    },
    // Nodes in the search results: those whose name contains the keyword, and their parents on the way up to "All"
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
      if (this.selectedEmpty) {
        return list;
      }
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
          // In "Selected" only, unchecked nodes are skipped
          if (this.onlyShowSelected && child.state === 0) {
            return;
          }
          walk(child, depth + 1);
        });
      };
      walk(this.root, 0);
      return list;
    },
    // In "Selected" only with nothing checked, no row is shown, like "Permission configuration"
    selectedEmpty() {
      return this.onlyShowSelected && this.root.state === 0;
    },
    // Virtual scrolling: take only the slice of rows that is visible in the viewport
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
    // When the container size changes (window resize, tab switch), recalculate how many rows fit in the viewport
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

    // While searching, only the nodes whose name contains the keyword and their parents on the way up to "All" are shown.
    // Loaded nodes are filtered by the keyword at once; nodes that are not loaded yet have to wait until the search below
    // has queried the data sources, so results appear progressively.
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

    // Which children of a node are shown in the search results.
    // Before the arrow is clicked: it is expanded only if a descendant's name matches, and only those matching descendants are shown;
    // one without a matching descendant (for example a data source found by name whose database names do not match) is collapsed by
    // default, and all its children are shown only after the arrow is clicked, so that they can be checked.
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
      // A new keyword is a new search; the arrow clicks of the previous search are not kept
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

    // The tree loads one level at a time, so content that has not been expanded is not in memory. A search loads everything below every data source,
    // exactly the same way as expanding by hand (the results go into the metadata cache, so a place that was searched does not have to be queried
    // again when expanded in the tree)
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

    // Load every level below a node. When a level fails to load it stops there, and the node keeps a red cross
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
      // What the parent passes back is exactly what was just emitted, so it does not need to be restored again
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

    // Restore the saved records as checked nodes
    async restoreEntries(entries) {
      if (!(await this.loadChildren(this.root))) {
        // Not even the environment list could be loaded; restore the whole set after "Retry" succeeds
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
          // When a whole environment is selected, expand it so that the data sources below are immediately visible as checked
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

    // After restoring, scroll to the first checked node. With a large scope and a long tree the checked node can be far down,
    // and the user would have to scroll to find it.
    // Only done when a role is opened and restored; the user is not interrupted while operating.
    scrollToCheckedRow() {
      const index = this.rows.findIndex((row) => row.node.state === 1);
      if (index < 0) {
        return;
      }
      // Leave a few rows above, so that it is visible which level the node belongs to
      this.$refs.body.scrollTop = Math.max(0, (index - OVERSCAN_ROWS) * ROW_HEIGHT);
    },

    // The data source or table it points to no longer exists, so the record is useless: no message is shown and it is simply dropped from the scope
    dropStaleEntries() {
      if (this.staleDropped) {
        this.staleDropped = false;
        this.emitChange();
      }
    },

    // A data source record does not carry the environment (so it is still found after the data source moves), so each environment is searched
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
          // While some environment is not loaded, the data source cannot be ruled out, so wait; if it is still missing once all are loaded, it no
          // longer exists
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

    // Result of restoring: records waiting for a retry are kept to continue later; records whose node no longer exists are counted and dropped from
    // the scope later
    takeRevealResult(result, entry, dsNode) {
      if (result === REVEAL_FAILED) {
        this.pendingPaths.push({ entry, dsNode });
      } else if (result === REVEAL_MISSING) {
        this.staleDropped = true;
      }
    },

    // Expand level by level along the name path, find the node and check it
    async reveal(dsNode, names) {
      // Expand all the way from the environment to the checked node, so that the restored result is visible at once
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

    // Whether node is on this path: the names from the data source downwards match level by level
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

    // After a level is loaded, continue restoring the records that were waiting for that level
    async resumePending(node) {
      if (node.isRoot && this.rootPending) {
        this.rootPending = false;
        await this.restoreEntries(this.appliedEntries);
        return;
      }

      // 1. Records whose path goes through this node. They are taken out first and then processed, so that processing does not trigger itself again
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

      // 2. Records whose data source was not found because its environment had not been loaded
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
      // A node whose last load failed is now being retried. Keep it expanded after the retry succeeds:
      // "All" and the parents expanded while restoring are already open; toggling here would collapse them once loading is done and hide the checks
      // that were just restored.
      if (node.loadFailed) {
        if (await this.loadChildren(node)) {
          node.expanded = true;
        }
        return;
      }
      // Do not toggle when loading fails: the node has no children yet, so marking it as expanded is pointless
      if (await this.loadChildren(node)) {
        node.expanded = !node.expanded;
      }
    },

    // Arrow in the search results: only changes which children this row shows in the results, not the normal expanded state of the node (the tree has
    // to go back to how it was when the keyword is cleared).
    // For a node whose load failed the click is a retry; after the retry succeeds, the search continues below it
    async toggleSearchExpand(node) {
      if (node.loadFailed) {
        if (await this.loadChildren(node)) {
          await this.searchBranch(node, this.searchSeq);
        }
        return;
      }
      node.searchOpen = !this.isSearchOpen(node);
    },

    // Returns whether this level was loaded. A failed load is recorded, and "Retry" loads it again
    async loadChildren(node) {
      if (node.loaded) {
        return true;
      }
      // A node is loaded only once at a time; later calls wait for the result of that load
      if (!node.loadingPromise) {
        node.loading = true;
        node.loadingPromise = this.requestChildren(node).then(async (failed) => {
          node.loading = false;
          node.loadFailed = failed;
          node.loadingPromise = null;
          if (!failed) {
            node.loaded = true;
            this.refreshStates();
            // Records that were not restored because this level had not been loaded are restored now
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
      // A node that really has nothing below no longer shows an expand arrow, the same as the tree on the apply-permissions page
      if (!node.isRoot && !node.children.length) {
        node.canExpand = false;
      }
      for (const child of node.children) {
        child.canExpand = await this.canExpand(child);
      }
      return false;
    },

    // Loads the same way as the tree on the apply-permissions page: environments, data sources and middle levels are loaded per level, and objects
    // below the last level are loaded per type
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

    // Whether a node has a next level depends on the levels declared by its data source, and on whether that level has permissions that can be
    // applied for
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

    // Only the checked node itself is recorded; descendants covered by it are not
    checkNode(node) {
      this.checkedKeys.add(node.key);
      this.forEachDescendant(node, (descendant) => this.checkedKeys.delete(descendant.key));
      this.mergeIntoAncestors(node.parent);
    },

    // Once all the descendants of a node are checked, the node itself is recorded instead. It is then shown as checked and saved as the parent,
    // with the same effect as checking the parent directly: descendants added later are included as well.
    mergeIntoAncestors(node) {
      while (node && node.children.length && node.children.every((child) => this.checkedKeys.has(child.key))) {
        node.children.forEach((child) => this.checkedKeys.delete(child.key));
        this.checkedKeys.add(node.key);
        node = node.parent;
      }
    },

    uncheckNode(node) {
      // If this node was checked together with its parent, the parent has to become "everything checked except this one"
      const ancestors = [];
      for (let current = node.parent; current; current = current.parent) {
        ancestors.unshift(current);
      }
      const checkedAncestor = ancestors.find((item) => this.checkedKeys.has(item.key));
      if (checkedAncestor) {
        this.checkedKeys.delete(checkedAncestor.key);
        // From that level down to the parent of this node: siblings that are not on this path are changed to individually checked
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

    // Calculates the display state of every node from the checked nodes: checked by itself, checked through its parent, or all descendants checked
    // means checked; some descendants checked means indeterminate
    refreshStates() {
      const walk = (node, inherited) => {
        const on = inherited || this.checkedKeys.has(node.key);
        // A node with no checkable descendants only looks at itself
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
      // Records that are not restored yet are kept as they are and are not lost when other checks are edited (they are only not loaded at the moment)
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

    // Whether the children of this row are shown. "Selected" only does not change the normal expanded state of nodes, and the tree goes back to how
    // it was when the switch is turned off.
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

    // Node text is the same as the tree on the apply-permissions page: a data source shows "description(address)"
    titleOf(node) {
      if (node.isRoot) {
        return this.$t('quan-bu');
      }
      return getNodeDisplayText(node);
    },

    // Icons in front of the nodes use the same set as the tree on the apply-permissions page: a data source uses the icon of its type, the rest use
    // the object type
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
// The tree sits in a bordered container on the page whose height is fixed. The tree must be as tall as the container (height: 100%),
// so that the scroll area below scrolls by itself; otherwise the tree grows to the height of its content and whatever exceeds the container is cut
// off.
.role-resource-tree {
  display: flex;
  height: 100%;
  flex-direction: column;
  min-height: 0;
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

// The tree sits in the same bordered container as "Permission configuration"; the left margin is aligned with it
.role-resource-tree__body {
  flex: 1;
  min-height: 0;
  padding: 17px 14px 17px 34px;
  overflow: auto;
}

// Same as .role-auth-empty in RoleEditorPage.vue; the negative margins undo the padding of the tree area
.role-resource-tree__empty {
  height: 220px;
  margin: -17px -14px -17px -34px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--text-tertiary);
}

.role-resource-tree__row {
  display: flex;
  align-items: center;
  // The row height is fixed; virtual scrolling is calculated from it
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

// The checkbox is the same component as in "Permission configuration"; only the same two adjustments are made here: margin and border radius
.role-resource-tree__checkbox {
  margin: 5px 8px 0 0;
}

.role-resource-tree :deep(.ant-checkbox-inner) {
  border-radius: 4px;
}

// The checked color follows the theme, the same as the handling for the tree in styles/antdv.less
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

// Failed-load mark: the same icon, size and theme color as the tree on the query page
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
