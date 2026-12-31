function normalizeQueryValue(value) {
  if (Array.isArray(value)) {
    return normalizeQueryValue(value[0]);
  }
  if (value === undefined || value === null) {
    return '';
  }
  return String(value).trim();
}

export function buildTableExportTicketQuery({ instanceId, dsType, catalog, schema, table }) {
  const normalizedInstanceId = normalizeQueryValue(instanceId);
  const normalizedTable = normalizeQueryValue(table);
  if (!normalizedInstanceId || !normalizedTable) {
    return null;
  }

  const query = {
    purpose: 'EXPORT',
    instanceId: normalizedInstanceId,
    table: normalizedTable
  };

  const normalizedCatalog = normalizeQueryValue(catalog);
  if (normalizedCatalog) {
    query.catalog = normalizedCatalog;
  }

  const normalizedSchema = normalizeQueryValue(schema);
  if (normalizedSchema) {
    query.schema = normalizedSchema;
  }

  const normalizedDsType = normalizeQueryValue(dsType);
  if (normalizedDsType) {
    query.dsType = normalizedDsType;
  }

  return query;
}

export function parseTableExportTicketQuery(query) {
  if (!query) {
    return null;
  }

  const purpose = normalizeQueryValue(query.purpose).toUpperCase();
  const instanceId = normalizeQueryValue(query.instanceId);
  const table = normalizeQueryValue(query.table);
  if (!['EXPORT', 'IMPORT'].includes(purpose) || !instanceId || !table) {
    return null;
  }

  return {
    purpose,
    instanceId,
    catalog: normalizeQueryValue(query.catalog),
    schema: normalizeQueryValue(query.schema),
    table,
    dsType: normalizeQueryValue(query.dsType)
  };
}

export function hasTableExportTicketQuery(query) {
  return Boolean(parseTableExportTicketQuery(query));
}

export function resolveDialectQualifier(dsSettingDef, dsType) {
  const constant = dsSettingDef?.[dsType]?.constant;
  const left = constant?.leftQualifier || '"';
  const right = constant?.rightQualifier || '"';
  return { left, right };
}

export function quoteSqlIdentifier(identifier, leftQualifier = '"', rightQualifier = '"') {
  const text = String(identifier);
  const escaped = text.split(rightQualifier).join(rightQualifier + rightQualifier);
  return `${leftQualifier}${escaped}${rightQualifier}`;
}

export function buildTableExportSelectSql({ schema, table, leftQualifier = '"', rightQualifier = '"' }) {
  const normalizedTable = normalizeQueryValue(table);
  if (!normalizedTable) {
    return '';
  }

  const quotedTable = quoteSqlIdentifier(normalizedTable, leftQualifier, rightQualifier);
  const normalizedSchema = normalizeQueryValue(schema);
  if (normalizedSchema) {
    const quotedSchema = quoteSqlIdentifier(normalizedSchema, leftQualifier, rightQualifier);
    return `SELECT * FROM ${quotedSchema}.${quotedTable};`;
  }
  return `SELECT * FROM ${quotedTable};`;
}
