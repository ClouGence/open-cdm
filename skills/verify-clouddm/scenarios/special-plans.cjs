'use strict';

// Console syntax follows the parsers in backend/clouddm-plugins (sql-redis, sql-kafka, sql-mongodb, sql-es,
// sql-iotdb, sql-greptimedb and ds-etcd). Every command targets only the generated fixture name.
const tableName = /^cdm_probe_[a-z0-9]{8,20}$/;
const steps = ['create', 'insert', 'read', 'update', 'remove', 'drop', 'ticket'];

// Redis and Valkey share the sql-redis grammar: one command per line, keys are exact.
const redis = {
  create: () => '',
  insert: t => `SET ${t} 101`,
  read: t => `GET ${t}`,
  update: t => `SET ${t} 202`,
  remove: t => `DEL ${t}`,
  drop: t => `DEL ${t}`,
  ticket: t => `SET ${t} 303`,
  shape: 'one row with the VALUE column; the cell is null when the key is absent'
};

// Documents are written with refresh=true so the next _search sees them.
const rest = {
  create: t => `PUT /${t}\n{"settings": {"number_of_shards": 1, "number_of_replicas": 0},`
    + ' "mappings": {"properties": {"v": {"type": "integer"}}}}',
  insert: t => `PUT /${t}/_create/1?refresh=true\n{"v": 101}`,
  read: t => `GET /${t}/_search\n{"size": 10, "query": {"match_all": {}}}`,
  update: t => `POST /${t}/_update/1?refresh=true\n{"doc": {"v": 202}}`,
  remove: t => `DELETE /${t}/_doc/1?refresh=true`,
  drop: t => `DELETE /${t}`,
  ticket: t => `PUT /${t}/_create/1?refresh=true\n{"v": 303}`,
  shape: 'one row per hit with _index, _id, _score and _source columns; _source is the JSON document {"v": n}'
};

const plans = {
  Redis: redis,
  Valkey: redis,
  // kafka-topics --delete matches the whole topic name, so the fixture name selects only itself.
  Kafka: {
    create: t => `kafka-topics --create --topic ${t} --partitions 1`,
    insert: t => `kafka-console-producer --topic ${t} --key probe --value 101`,
    read: t => `kafka-console-consumer --topic ${t} --from-beginning --max-messages 10 --timeout-ms 5000`,
    update: null,
    remove: null,
    drop: t => `kafka-topics --delete --topic ${t} --if-exists`,
    ticket: t => `kafka-console-producer --topic ${t} --key probe --value 303`,
    reasons: {
      update: 'Kafka records are immutable and CloudDM only offers kafka-console-producer, kafka-console-consumer and kafka-topics',
      remove: 'CloudDM cannot delete single Kafka records or send tombstones: --value \'\' produces an empty string, not null'
    },
    shape: 'one row per record with TOPIC, PARTITION, OFFSET, TIMESTAMP, TIMESTAMP-TYPE, KEY, VALUE;'
      + ' the single partition keeps offset order, so the last row holds the current value',
    latest: true
  },
  MongoDB: {
    create: t => `db.createCollection("${t}")`,
    insert: t => `db.getCollection("${t}").insertOne({"_id": "probe", "v": 101})`,
    read: t => `db.getCollection("${t}").find({"_id": "probe"}, {"_id": 0, "v": 1})`,
    update: t => `db.getCollection("${t}").updateOne({"_id": "probe"}, {"$set": {"v": 202}})`,
    remove: t => `db.getCollection("${t}").deleteOne({"_id": "probe"})`,
    drop: t => `db.getCollection("${t}").drop()`,
    ticket: t => `db.getCollection("${t}").insertOne({"_id": "probe", "v": 303})`,
    shape: 'the projection leaves one v column; no rows when the document is absent'
  },
  ElasticSearch: rest,
  OpenSearch: rest,
  Etcd: {
    create: () => '',
    insert: t => `put ${t} 101`,
    read: t => `get ${t}`,
    update: t => `put ${t} 202`,
    remove: t => `del ${t}`,
    drop: t => `del ${t}`,
    ticket: t => `put ${t} 303`,
    shape: 'one row with key and value columns; no rows when the key is absent'
  },
  // TREE is the default catalog of an IoTDB session. Writing the same timestamp again overwrites the point.
  IoTDB: {
    catalog: 'TREE',
    create: t => `CREATE TIMESERIES root.cdmops.${t}.v WITH DATATYPE=INT32, ENCODING=RLE`,
    insert: t => `INSERT INTO root.cdmops.${t} (time, v) VALUES (1, 101)`,
    read: t => `SELECT v FROM root.cdmops.${t} WHERE time = 1`,
    update: t => `INSERT INTO root.cdmops.${t} (time, v) VALUES (1, 202)`,
    remove: t => `DELETE FROM root.cdmops.${t}.v WHERE time = 1`,
    drop: t => `DELETE TIMESERIES root.cdmops.${t}.v`,
    ticket: t => `INSERT INTO root.cdmops.${t} (time, v) VALUES (1, 303)`,
    shape: 'Time and root.cdmops.<fixture>.v columns; no rows when the point is absent'
  },
  // GreptimeDB has no UPDATE; a row with the same primary key and time index replaces the old one.
  GreptimeDB: {
    create: t => `CREATE TABLE ${t} (ts TIMESTAMP TIME INDEX, probe_id INT, v INT, PRIMARY KEY (probe_id));`,
    insert: t => `INSERT INTO ${t} (ts, probe_id, v) VALUES (1000, 1, 101);`,
    read: t => `SELECT v FROM ${t} WHERE probe_id = 1;`,
    update: t => `INSERT INTO ${t} (ts, probe_id, v) VALUES (1000, 1, 202);`,
    remove: t => `DELETE FROM ${t} WHERE probe_id = 1 AND ts = 1000;`,
    drop: t => `DROP TABLE ${t};`,
    ticket: t => `INSERT INTO ${t} (ts, probe_id, v) VALUES (1000, 1, 303);`,
    shape: 'one v column; no rows when the row is absent'
  }
};

function number(cell) {
  if (cell && typeof cell === 'object' && 'value' in cell) cell = cell.value;
  if (cell === null || cell === undefined) return null;
  if (typeof cell === 'string') {
    const text = cell.trim();
    if (text.startsWith('{')) {
      try {
        cell = JSON.parse(text);
      } catch {
        return NaN;
      }
    } else if (!text || /^(null|\(nil\)|nil)$/i.test(text)) {
      return null;
    } else {
      cell = text.replace(/^"|"$/g, '');
    }
  }
  if (typeof cell === 'object') {
    // An ES _source document, or MongoDB extended JSON such as {"$numberInt": "101"}.
    const key = ['v', '$numberInt', '$numberLong', '$numberDouble'].find(name => Object.hasOwn(cell, name));
    return key ? number(cell[key]) : NaN;
  }
  const value = Number(cell);
  return Number.isFinite(value) ? value : NaN;
}

// Rows follow live-query.cjs: an array of cell arrays. Objects keyed by column are accepted too.
function current(rows, latest) {
  if (!Array.isArray(rows)) throw new TypeError('rows must be an array');
  const values = rows.map(row => {
    const cells = Array.isArray(row) ? row : Object.values(row || {});
    const source = cells.find(cell => (typeof cell === 'string' && cell.trim().startsWith('{'))
      || (cell !== null && typeof cell === 'object' && Object.hasOwn(cell, 'v')));
    return number(source ?? cells[cells.length - 1]);
  });
  if (latest) return values.length ? values[values.length - 1] : null;
  const present = values.filter(value => value !== null);
  return present.length > 1 ? NaN : present[0] ?? null;
}

function plan(type, table) {
  if (typeof type !== 'string' || !Object.hasOwn(plans, type)) {
    throw new TypeError('No special CRUD plan for data source type ' + JSON.stringify(type));
  }
  if (typeof table !== 'string' || !tableName.test(table)) {
    throw new TypeError('Probe table must match ' + tableName + ', got ' + JSON.stringify(table));
  }
  const spec = plans[type];
  const result = Object.fromEntries(steps.map(step => [step, spec[step] && spec[step](table)]));
  return Object.freeze({
    ...result,
    reasons: Object.freeze({...spec.reasons}),
    ...(spec.catalog && {catalog: spec.catalog}),
    shape: spec.shape,
    // A numeric zero is a value, not an absent record.
    check(rows, expected) {
      const value = current(rows, spec.latest);
      if (expected === null || expected === undefined || expected === 0) return value === null;
      return value === expected;
    }
  });
}

module.exports = {plan};
