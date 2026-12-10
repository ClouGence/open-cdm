/**
 * Parses a MongoDB cell display value into an EJSON-compatible JS value for MQL filter clauses.
 */
export function parseMongoCellValue(raw) {
  if (raw === undefined || raw === null) return null;
  if (typeof raw !== 'string') return raw;

  const trimmed = raw.trim();
  if (!trimmed) return raw;

  const oidMatch = trimmed.match(/^ObjectId\(["']([0-9a-fA-F]{24})["']\)$/);
  if (oidMatch) return { $oid: oidMatch[1] };

  const dateMatch = trimmed.match(/^ISODate\(["'](.+)["']\)$/);
  if (dateMatch) return { $date: dateMatch[1] };

  const decMatch = trimmed.match(/^NumberDecimal\(["'](.+)["']\)$/);
  if (decMatch) return { $numberDecimal: decMatch[1] };

  try {
    return JSON.parse(trimmed);
  } catch (e) {
    return raw;
  }
}

/**
 * Builds generateDml / saveData payload for MongoDB DOCUMENT mode from standard row models.
 */
export function buildMongoChangeRowsPayload(rows = []) {
  const changeRows = [];
  const renewData = {};

  rows.forEach((row, idx) => {
    if (!row) return;

    if (row.isNew) {
      if (row.markedDelete) return;
      const newData = {};
      Object.entries(row.values || {}).forEach(([key, val]) => {
        if (val === undefined) return;
        if (val === null && !row.explicitNull?.[key]) return;
        if (key === '_id' && val === '') return;
        newData[key] = val;
      });
      const change = {
        newData,
        sequence: idx,
        type: 'createParam',
        dmlType: 'INSERT'
      };
      changeRows.push(change);
      renewData[idx] = change;
      return;
    }

    const origId = row.originalValues?._id;
    const whereData = origId !== undefined && origId !== null && origId !== '' ? { _id: origId } : {};

    if (row.markedDelete) {
      const change = {
        whereData,
        sequence: idx,
        type: 'deleteParam',
        dmlType: 'DELETE'
      };
      changeRows.push(change);
      renewData[idx] = change;
      return;
    }

    const dirtyKeys = Object.keys(row.dirtyFields || {}).filter((key) => row.dirtyFields[key] && key !== '_id');
    const unsetKeys = Object.keys(row.unsetFields || {}).filter((key) => row.unsetFields[key] && key !== '_id');
    if (!dirtyKeys.length && !unsetKeys.length) return;

    const unsetSet = new Set(unsetKeys);
    const newData = {};
    dirtyKeys.forEach((key) => {
      if (!unsetSet.has(key)) {
        newData[key] = row.values[key] === undefined ? null : row.values[key];
      }
    });

    if (!Object.keys(newData).length && !unsetKeys.length) return;

    const change = {
      whereData,
      newData,
      unsetFields: unsetKeys.length ? unsetKeys : undefined,
      sequence: idx,
      type: 'updateParam',
      dmlType: 'UPDATE'
    };
    changeRows.push(change);
    renewData[idx] = change;
  });

  return { changeRows, renewData };
}

/**
 * Validates that a MongoDB Filter or Sort input is empty or a valid JSON object.
 */
export function validateMongoJsonInput(raw) {
  const trimmed = String(raw || '').trim();
  if (!trimmed) return { valid: true, error: '' };
  try {
    const parsed = JSON.parse(trimmed);
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      return { valid: false, error: 'Must be a JSON object (e.g. { "field": 1 })' };
    }
    return { valid: true, error: '' };
  } catch (e) {
    return { valid: false, error: e.message };
  }
}

/**
 * Builds a MongoDB filter object for a cell quick-filter action.
 */
export function buildMongoFilterClause(field, rawValue, operator = '=') {
  if (!field) return null;
  if (operator === 'is_null') return { [field]: null };
  if (operator === 'exists') return { [field]: { $exists: true } };
  if (operator === 'not_exists') return { [field]: { $exists: false } };

  const value = parseMongoCellValue(rawValue);
  if (operator === '!=') return { [field]: { $ne: value } };
  return { [field]: value };
}

/**
 * Merges a new filter object into an existing MQL filter JSON string.
 */
export function appendMongoFilter(existingFilter, clauseObj) {
  if (!clauseObj) return existingFilter || '';
  const trimmed = String(existingFilter || '').trim();
  if (!trimmed || trimmed === '{}') {
    return JSON.stringify(clauseObj);
  }
  try {
    const existing = JSON.parse(trimmed);
    if (existing && typeof existing === 'object' && !Array.isArray(existing)) {
      if (Array.isArray(existing.$and)) {
        return JSON.stringify({ ...existing, $and: [...existing.$and, clauseObj] });
      }
      return JSON.stringify({ $and: [existing, clauseObj] });
    }
  } catch (e) {
    // Fallback to replacing with clauseObj if existing is unparseable
  }
  return JSON.stringify(clauseObj);
}

/**
 * Converts table sort configs into MongoDB sort JSON string, e.g. { "age": -1, "name": 1 }.
 */
export function buildMongoSortJson(sortConfigs = []) {
  const valid = (sortConfigs || []).filter((s) => s.column && s.sortBy);
  if (!valid.length) return '';
  const sortObj = {};
  valid.forEach((s) => {
    sortObj[s.column] = s.sortBy === 'desc' ? -1 : 1;
  });
  return JSON.stringify(sortObj);
}
