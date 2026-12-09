import axios from 'axios';
import { filterLeafGroup } from '@/utils/datasourceBrowser';
import { AUTH_ELEMENT_TYPES, ELEMENT_TYPE_MAP, ELEMENT_REVERSE_TYPE_MAP, START_RECORD_NAMES_CONUT } from './constant';

/**
 *
 * @param {tree}
 * @returns flatteenTree
 */
function flattenTree(tree) {
  const result = [];
  function traverse(nodes) {
    if (!Array.isArray(nodes)) return;
    nodes.forEach((node) => {
      result.push(node);
      if (node?.children && node?.children?.length > 0) {
        traverse(node.children);
      }
    });
  }
  traverse(tree);
  return result;
}

/**
 *
 * @param {tree, key}
 * @returns node || null
 */
function findNodeByKey(tree, key, maxDepth = 7, currentDepth = 0) {
  if (!Array.isArray(tree) || currentDepth >= maxDepth) return null;

  for (const node of tree) {
    if (node.key === key) {
      return node;
    }
    if (node.children) {
      const found = findNodeByKey(node.children, key, maxDepth, currentDepth + 1);
      if (found) return found;
    }
  }
  return null;
}

/**
 *
 * @param {node} Enter the node tree node, which must have at leastlevels, objName, parent field
 * @returns string[], returns namesList
 * @description In treenode node, the current node begins to run all over the top, until the level START RECORD NAMES CONUT is finally found and the field of objNames returns nameslist
 */
function getResTypeToNames(node = {}) {
  let nodeLevelsLength = node?.levels?.length;
  let curNode = node;
  const resNames = [];
  while (nodeLevelsLength > START_RECORD_NAMES_CONUT && curNode?.parent) {
    resNames.push(curNode?.objName);
    curNode = curNode?.parent;
    nodeLevelsLength--;
  }
  return resNames.reverse();
}

const fetchWithTimeout = (requestFunc, timeout = 20000) => {
  const source = axios.CancelToken.source();

  return new Promise((resolve, reject) => {
    const timeoutId = setTimeout(() => {
      source.cancel('请求超时');
      reject(new Error('请求超时'));
    }, timeout);

    requestFunc({
      cancelToken: source.token
    })
      .then((response) => {
        clearTimeout(timeoutId);
        resolve(response);
      })
      .catch((error) => {
        clearTimeout(timeoutId);
        if (axios.isCancel(error)) {
          reject(new Error(`请求取消: ${error.message}`));
        } else {
          reject(error);
        }
      });
  });
};

// ---------------------------------------------------------------------------------------
// 下面几个函数描述资源树的结构和显示方式：节点类型、下一层怎么加载、请求路径、显示文字。
// 申请权限的树（Permission.vue）和角色资源配置的树（RoleResourceTree.vue）共用，保证两边的树一致。
// ---------------------------------------------------------------------------------------

/**
 *
 * @param {node} 数据源节点，地址取自它的 objAttr
 * @returns string, 数据源的地址，例如 127.0.0.1:3306
 */
function getNodeHostText(node) {
  const attr = node?.objAttr || {};
  const host = attr.dsHost || attr.host || attr.publicHost || attr.privateHost || '';
  const port = attr.dsPort || attr.port || attr.publicPort || attr.privatePort || '';
  if (!host || !port) {
    return host || port;
  }
  const hostText = String(host);
  const portText = String(port);
  if (hostText.endsWith(`:${portText}`) || /:\d+(\/.*)?$/.test(hostText)) {
    return hostText;
  }
  return `${hostText}:${portText}`;
}

/**
 *
 * @param {node}
 * @returns string, 节点的显示文字：数据源是“描述(地址)”，其他对象有描述时是“名称(描述)”
 * @description 申请权限的树和角色资源配置的树都按这个显示，保证两边看起来一样
 */
function getNodeDisplayText(node) {
  if (!node?.objName) {
    return '';
  }
  const isInstance = Boolean(node?.objAttr?.dsType) || ['Instance', 'INSTANCE'].includes(node?.objType);
  if (!isInstance) {
    if (node.objDesc) {
      return `${node.objName}(${node.objDesc})`;
    }
    return node.objName;
  }
  const desc = node.objDesc || node.objName;
  const host = getNodeHostText(node);
  if (host) {
    return `${desc}(${host})`;
  }
  return desc;
}

/**
 *
 * @param {node}
 * @returns string, 统一后的对象类型，例如 Schema -> SCHEMA
 */
function getNodeType(node) {
  return ELEMENT_TYPE_MAP[node?.objType] || node?.objType;
}

/**
 *
 * @param {elementType}
 * @returns string, 接口使用的对象类型，例如 TABLE -> Table
 */
function normalizeAuthElementType(elementType) {
  const normalized = elementType === 'EXTERNAL_SCHEMA' ? 'SCHEMA' : elementType === 'EXTERNAL_CATALOG' ? 'CATALOG' : elementType;
  return ELEMENT_REVERSE_TYPE_MAP[normalized] || normalized;
}

function isSupportedAuthElementType(elementType) {
  return AUTH_ELEMENT_TYPES.includes(normalizeAuthElementType(elementType));
}

/**
 *
 * @param {node, dsType, dsSettingDef} dsType 是节点所属数据源的类型，dsSettingDef 是各数据源类型声明的层级
 * @returns string, 加载这个节点的下一层时要用的对象类型；空字符串表示它下面没有可加载的层级
 * @description 数据源的树有几层由各数据源插件声明：categories.levels 是层级列表，leafGroup 是最后一级下面挂的对象类型
 */
function getNextElementType(node, dsType, dsSettingDef) {
  if (!node) {
    return 'Env';
  }
  const nodeType = getNodeType(node);
  if (dsType) {
    const categories = dsSettingDef?.[dsType]?.categories || {};
    const typeLevels = (categories.levels || []).map((level) => ELEMENT_TYPE_MAP[level] || level);
    if (typeLevels.length) {
      const idx = typeLevels.indexOf(nodeType || '');
      if (idx === -1) {
        return '';
      }
      if (idx < typeLevels.length - 1) {
        // 还没到最后一级：下一层就是层级列表里的下一项
        return ELEMENT_REVERSE_TYPE_MAP[typeLevels[idx + 1]] || typeLevels[idx + 1];
      }
      // 最后一级：下一层是它下面挂的对象，优先用表
      const leafGroup = filterLeafGroup(categories.leafGroup?.[typeLevels[idx]], node.objAttr);
      const leafTypes = leafGroup.map((leaf) => (typeof leaf === 'string' ? leaf : leaf?.type)).filter(Boolean);
      const tableLeafType = leafTypes.find((leafType) => normalizeAuthElementType(leafType) === 'Table');
      const authLeafType = tableLeafType || leafTypes.find((leafType) => isSupportedAuthElementType(leafType));
      return authLeafType ? normalizeAuthElementType(authLeafType) : '';
    }
  }
  return '';
}

/**
 *
 * @param {node} 树节点，需要带 levels、objName、parent
 * @returns string[], 加载这个节点的下一层时请求里带的路径：前两项是环境和数据源的编号，后面是从数据源往下的名称
 * @description 申请权限、授权和角色资源配置都按这个路径定位节点；角色资源配置保存的就是去掉前两项之后的部分
 */
function getRequestLevels(node) {
  if (!node) return [];
  let resPath = node?.levels;

  if (node?.levels?.length > START_RECORD_NAMES_CONUT) {
    resPath = node.levels.slice(0, 2).concat(node.objName);

    const parentNames = [];
    let curNode = node.parent;
    while (curNode && curNode.levels?.length > START_RECORD_NAMES_CONUT) {
      parentNames.push(curNode.objName);
      curNode = curNode.parent;
    }
    resPath = resPath.concat(parentNames);
  }
  // Special treatment for CATALOG.
  if (resPath.length === 4) {
    [resPath[2], resPath[3]] = [resPath[3], resPath[2]];
  }
  return resPath;
}

export {
  flattenTree,
  getResTypeToNames,
  findNodeByKey,
  fetchWithTimeout,
  getNodeType,
  normalizeAuthElementType,
  isSupportedAuthElementType,
  getNextElementType,
  getRequestLevels,
  getNodeDisplayText
};
