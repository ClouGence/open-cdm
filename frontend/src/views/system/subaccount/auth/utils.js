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
// The functions below describe the structure and display of the resource tree: node type, how the next level is loaded, request path and display text.
// They are shared by the permission application tree (Permission.vue) and the role resource scope tree (RoleResourceTree.vue), so that both trees stay consistent.
// ---------------------------------------------------------------------------------------

/**
 *
 * @param {node} data source node, whose address is taken from its objAttr
 * @returns string, address of the data source, for example 127.0.0.1:3306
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
 * @returns string, display text of the node: "description(address)" for a data source, "name(description)" for other objects that have a description
 * @description Used by both the permission application tree and the role resource scope tree, so that they look the same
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
 * @returns string, normalized object type, for example Schema -> SCHEMA
 */
function getNodeType(node) {
  return ELEMENT_TYPE_MAP[node?.objType] || node?.objType;
}

/**
 *
 * @param {elementType}
 * @returns string, object type used by the API, for example TABLE -> Table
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
 * @param {node, dsType, dsSettingDef} dsType is the type of the data source the node belongs to, dsSettingDef is the levels declared by each data source type
 * @returns string, object type to use when loading the next level of this node; an empty string means it has no loadable level below
 * @description How many levels a data source tree has is declared by each data source plugin: categories.levels is the list of levels, leafGroup is the object type attached below the last level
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
        // Not the last level yet: the next level is the next item in the level list
        return ELEMENT_REVERSE_TYPE_MAP[typeLevels[idx + 1]] || typeLevels[idx + 1];
      }
      // Last level: the next level is the objects attached below it, tables first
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
 * @param {node} tree node, which needs levels, objName and parent
 * @returns string[], path sent in the request when loading the next level of this node: the first two items are the environment id and the data source id, followed by the names from the data source downwards
 * @description Permission application, authorization and role resource scope all locate a node by this path; what the role resource scope stores is the part after the first two items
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
