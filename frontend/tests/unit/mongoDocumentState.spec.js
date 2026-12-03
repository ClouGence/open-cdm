import { formatSqlDocument } from '@/components/editor/sqlFormat';
import {
  appendMongoFilter,
  buildMongoChangeRowsPayload,
  buildMongoFilterClause,
  buildMongoSortJson,
  parseMongoCellValue,
  validateMongoJsonInput
} from '@/views/sql/components/dataEditor/mongoDocumentState';

describe('mongoDocumentState', () => {
  test('parses MongoDB shell literals and JSON cell values cleanly', () => {
    expect(parseMongoCellValue('ObjectId("65f1234567890abcdef12345")')).toEqual({ $oid: '65f1234567890abcdef12345' });
    expect(parseMongoCellValue('ISODate("2026-01-01T00:00:00Z")')).toEqual({ $date: '2026-01-01T00:00:00Z' });
    expect(parseMongoCellValue('NumberDecimal("12.345")')).toEqual({ $numberDecimal: '12.345' });
    expect(parseMongoCellValue('65f1234567890abcdef12345')).toBe('65f1234567890abcdef12345');
    expect(parseMongoCellValue('true')).toBe(true);
    expect(parseMongoCellValue('42')).toBe(42);
    expect(parseMongoCellValue(null)).toBeNull();
  });

  test('computes minimal $set/$unset, insertOne, and deleteOne payloads from standard row models', () => {
    const id = 'ObjectId("65f1234567890abcdef12345")';
    const rows = [
      // Row 0: $set + $unset
      {
        isNew: false,
        markedDelete: false,
        originalValues: { _id: id, name: 'Alice', oldField: 'x', keep: '1' },
        values: { _id: id, name: 'Bob', oldField: undefined, keep: '1', nilField: null },
        dirtyFields: { name: true, nilField: true, oldField: true },
        unsetFields: { oldField: true }
      },
      // Row 1: delete
      {
        isNew: false,
        markedDelete: true,
        originalValues: { _id: '{"tenant":"t1","seq":1}', v: '1' },
        values: { _id: '{"tenant":"t1","seq":1}', v: '1' },
        dirtyFields: {}
      },
      // Row 2: insert
      {
        isNew: true,
        markedDelete: false,
        originalValues: {},
        values: { _id: '', title: 'new doc', count: '5' },
        explicitNull: {}
      }
    ];

    const { changeRows } = buildMongoChangeRowsPayload(rows);
    expect(changeRows).toHaveLength(3);

    expect(changeRows[0].dmlType).toBe('UPDATE');
    expect(changeRows[0].whereData._id).toBe(id);
    expect(changeRows[0].newData).toEqual({ name: 'Bob', nilField: null });
    expect(changeRows[0].unsetFields).toEqual(['oldField']);

    expect(changeRows[1].dmlType).toBe('DELETE');
    expect(changeRows[1].whereData._id).toBe('{"tenant":"t1","seq":1}');

    expect(changeRows[2].dmlType).toBe('INSERT');
    expect(changeRows[2].newData).toEqual({ title: 'new doc', count: '5' });
  });

  test('builds and validates MQL filter and sort JSON', () => {
    expect(validateMongoJsonInput('').valid).toBe(true);
    expect(validateMongoJsonInput('{"a": 1}').valid).toBe(true);
    expect(validateMongoJsonInput('[1, 2]').valid).toBe(false);
    expect(validateMongoJsonInput('{bad').valid).toBe(false);

    const c1 = buildMongoFilterClause('_id', 'ObjectId("65f1234567890abcdef12345")', '=');
    const f1 = appendMongoFilter('', c1);
    expect(JSON.parse(f1)).toEqual({ _id: { $oid: '65f1234567890abcdef12345' } });

    const c2 = buildMongoFilterClause('deletedAt', null, 'is_null');
    const f2 = appendMongoFilter(f1, c2);
    expect(JSON.parse(f2)).toEqual({ $and: [{ _id: { $oid: '65f1234567890abcdef12345' } }, { deletedAt: null }] });

    const sortJson = buildMongoSortJson([
      { column: 'age', sortBy: 'desc' },
      { column: 'name', sortBy: 'asc' }
    ]);
    expect(JSON.parse(sortJson)).toEqual({ age: -1, name: 1 });
  });

  test('formats MongoDB MQL statements cleanly for default preview', () => {
    const raw = 'db.getCollection("edit_custom_ids").updateOne({"_id":{"$numberInt":"100"}}, {"$set":{"v":{"$numberInt":"555"}}});';
    const formatted = formatSqlDocument(raw, 'MongoDB');
    expect(formatted).toContain('db.getCollection("edit_custom_ids").updateOne(\n');
    expect(formatted).toContain('"$numberInt": "100"');
    expect(formatted).toContain('"$numberInt": "555"');
    expect(formatted.endsWith(');')).toBe(true);
  });
});
