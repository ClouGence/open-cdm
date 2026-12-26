'use strict';

const types = [
  'MySQL', 'Oracle', 'SQLServer', 'PostgreSQL', 'CockroachDB', 'Halo', 'MariaDB', 'TiDB', 'Dameng',
  'KingbaseESPostgreSQL', 'KingbaseESMySQL', 'KingbaseESOracle', 'KingbaseESSQLServer',
  'GoldenDBMySQL', 'GoldenDBOracle', 'YashanDBOracle', 'YashanDBMySQL', 'OceanBase', 'ObForOracle',
  'Db2', 'Db2Fori', 'Hana', 'GaussDBForOpenGauss', 'GaussDB', 'PolarDbMySQL', 'PolarDbX', 'PolarDBPg',
  'StarRocks', 'Doris', 'SelectDB', 'ClickHouse', 'Greenplum', 'Cloudberry',
  'AdbForMySQL', 'Redshift', 'Hologres', 'MaxCompute'
];
// Prefix keeps every statement on a disposable fixture; 30 characters fits Oracle 11g and Db2 limits.
const tableName = /^cdm_probe_[a-z0-9]{8,20}$/;

const standard = {
  create: t => `CREATE TABLE ${t} (id INTEGER NOT NULL PRIMARY KEY, cdm_value INTEGER)`,
  insert: t => `INSERT INTO ${t} (id, cdm_value) VALUES (1, 101)`,
  read: t => `SELECT COALESCE(MAX(cdm_value), 0) AS cdm_check FROM ${t} WHERE id = 1`,
  update: t => `UPDATE ${t} SET cdm_value = 202 WHERE id = 1`,
  remove: t => `DELETE FROM ${t} WHERE id = 1`,
  drop: t => `DROP TABLE ${t}`,
  ticket: t => `INSERT INTO ${t} (id, cdm_value) VALUES (1, 303)`
};

// UPDATE and DELETE need a key model; single replica and bucket let one-BE test clusters create the table.
const keyed = (model, properties) => t => `CREATE TABLE ${t} (id INT NOT NULL, cdm_value INT) ${model} (id)`
  + ' DISTRIBUTED BY HASH (id) BUCKETS 1' + (properties ? ' PROPERTIES ("replication_num" = "1")' : '');
const purge = {drop: t => `DROP TABLE ${t} PURGE`};

const dialects = {
  Oracle: purge,
  ObForOracle: purge,
  StarRocks: {create: keyed('PRIMARY KEY', true)},
  Doris: {create: keyed('UNIQUE KEY', true)},
  // Managed SelectDB owns replica placement.
  SelectDB: {create: keyed('UNIQUE KEY', false)},
  // Mutations are asynchronous unless the statement waits for them.
  ClickHouse: {
    create: t => `CREATE TABLE ${t} (id Int32, cdm_value Int32) ENGINE = MergeTree ORDER BY id`,
    update: t => `ALTER TABLE ${t} UPDATE cdm_value = 202 WHERE id = 1 SETTINGS mutations_sync = 2`,
    remove: t => `ALTER TABLE ${t} DELETE WHERE id = 1 SETTINGS mutations_sync = 2`
  },
  // Only transactional tables accept UPDATE and DELETE; BIGINT works without the 2.0 type system.
  MaxCompute: {
    create: t => `CREATE TABLE ${t} (id BIGINT, cdm_value BIGINT) TBLPROPERTIES ("transactional" = "true") LIFECYCLE 1`
  }
};

function plan(type, table) {
  if (typeof type !== 'string' || !types.includes(type)) {
    throw new TypeError('No SQL CRUD plan for data source type ' + JSON.stringify(type));
  }
  if (typeof table !== 'string' || !tableName.test(table)) {
    throw new TypeError('Probe table must match ' + tableName + ', got ' + JSON.stringify(table));
  }
  const steps = {...standard, ...dialects[type]};
  return Object.freeze(Object.fromEntries(Object.entries(steps).map(([step, sql]) => [step, sql(table)])));
}

module.exports = {plan};
