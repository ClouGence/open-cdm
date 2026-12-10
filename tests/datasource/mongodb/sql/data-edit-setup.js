// MongoDB Data Editor Test Dataset Setup (run in mongosh against a disposable test database)
// Usage: mongosh "mongodb://localhost:27017/mongo_data_edit_test" tests/datasource/mongodb/sql/data-edit-setup.js

db.dropDatabase();

// 1. Full BSON types + Missing vs null vs ""
db.edit_bson_types.insertMany([
  {
    _id: ObjectId("65f1234567890abcdef12345"),
    strVal: "hello 中文 O'Reilly",
    emptyStr: "",
    nullVal: null,
    int32Val: NumberInt(42),
    int64Val: NumberLong("9007199254740993"),
    doubleVal: 3.14159,
    decimalVal: NumberDecimal("12345678901234567890.12345678"),
    boolVal: true,
    dateVal: ISODate("2026-10-02T12:34:56.789Z"),
    nestedObj: { city: "Hangzhou", meta: { level: 3, active: true } },
    tagsArr: ["alpha", "beta", { k: "v" }],
    binVal: BinData(0, "AAECAw=="),
    regexVal: /^abc.*$/i,
    tsVal: Timestamp(1700000000, 1)
  },
  {
    _id: ObjectId("65f1234567890abcdef12346"),
    strVal: "missing-fields-doc",
    nullVal: null
    // int32Val, nestedObj, tagsArr intentionally missing
  }
]);

// 2. Diverse _id types (ObjectId, 24-hex String, Int32, Int64, Composite Object)
db.edit_custom_ids.insertMany([
  { _id: ObjectId("65f1234567890abcdef00001"), kind: "oid", v: 1 },
  { _id: "65f1234567890abcdef00001", kind: "hex_string_same_chars", v: 2 },
  { _id: NumberInt(100), kind: "int32", v: 3 },
  { _id: NumberLong("9007199254740995"), kind: "int64", v: 4 },
  { _id: { tenant: "t1", seq: 1 }, kind: "composite_object", v: 5 }
]);

// 3. Schemaless collection with heterogeneous fields
db.edit_schemaless.insertMany([
  { name: "Alice", age: 30, role: "admin" },
  { name: "Bob", email: "bob@example.com", active: true },
  { title: "No name field", score: NumberDecimal("99.5") }
]);

// 4. Special collection name (dot & hyphen)
db.getCollection("edit_special.name-1").insertOne({ k: "special", count: NumberInt(1) });

// 5. Empty collection
db.createCollection("edit_empty");

// 6. Capped collection (read-only in editor)
db.createCollection("edit_capped", { capped: true, size: 65536, max: 100 });
db.edit_capped.insertOne({ msg: "capped-log-1" });

// 7. Read-only MongoDB View
db.createView("edit_view", "edit_bson_types", [{ $project: { strVal: 1, int32Val: 1 } }]);

// 8. Pagination & sorting dataset (25 docs with duplicate group keys)
const pagingDocs = [];
for (let i = 1; i <= 25; i++) {
  pagingDocs.push({ seq: i, group: i % 3 === 0 ? "A" : "B", score: i % 5 });
}
db.edit_paging.insertMany(pagingDocs);

// 9. Replay destination collection
db.createCollection("edit_replay");
