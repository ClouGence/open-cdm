import {
  buildTableExportSelectSql,
  buildTableExportTicketQuery,
  hasTableExportTicketQuery,
  parseTableExportTicketQuery,
  resolveDialectQualifier
} from '../../src/views/ticket/tableExportPrefill';

describe('table export ticket prefill helpers', () => {
  it('builds and parses query params for one-level and two-level databases', () => {
    const mysqlQuery = buildTableExportTicketQuery({
      instanceId: 12,
      dsType: 'MySQL',
      catalog: '',
      schema: 'app_db',
      table: 'orders'
    });
    expect(mysqlQuery).toEqual({
      purpose: 'EXPORT',
      instanceId: '12',
      schema: 'app_db',
      table: 'orders',
      dsType: 'MySQL'
    });
    expect(hasTableExportTicketQuery(mysqlQuery)).toBe(true);
    expect(parseTableExportTicketQuery(mysqlQuery)).toEqual({
      purpose: 'EXPORT',
      instanceId: '12',
      catalog: '',
      schema: 'app_db',
      table: 'orders',
      dsType: 'MySQL'
    });

    const pgQuery = buildTableExportTicketQuery({
      instanceId: '25',
      dsType: 'PostgreSQL',
      catalog: 'biz_db',
      schema: 'public',
      table: 'users'
    });
    expect(pgQuery).toEqual({
      purpose: 'EXPORT',
      instanceId: '25',
      catalog: 'biz_db',
      schema: 'public',
      table: 'users',
      dsType: 'PostgreSQL'
    });
    expect(parseTableExportTicketQuery(pgQuery)).toEqual({
      purpose: 'EXPORT',
      instanceId: '25',
      catalog: 'biz_db',
      schema: 'public',
      table: 'users',
      dsType: 'PostgreSQL'
    });
  });

  it('rejects incomplete or non-export queries and unwraps array query values', () => {
    expect(buildTableExportTicketQuery({ instanceId: '', table: 'orders' })).toBeNull();
    expect(buildTableExportTicketQuery({ instanceId: '12', table: '' })).toBeNull();
    expect(parseTableExportTicketQuery({ purpose: 'EXECUTE', instanceId: '12', table: 'orders' })).toBeNull();
    expect(hasTableExportTicketQuery({ purpose: 'EXPORT', instanceId: '12' })).toBe(false);

    expect(
      parseTableExportTicketQuery({
        purpose: ['export'],
        instanceId: ['18'],
        catalog: ['sales'],
        schema: ['dbo'],
        table: ['invoices'],
        dsType: ['SQLServer']
      })
    ).toEqual({
      purpose: 'EXPORT',
      instanceId: '18',
      catalog: 'sales',
      schema: 'dbo',
      table: 'invoices',
      dsType: 'SQLServer'
    });
  });

  it('builds schema-qualified SELECT SQL with dialect qualifiers and escaping', () => {
    expect(
      buildTableExportSelectSql({
        schema: 'cc_ddl_mysql8',
        table: 'ddl_binary',
        leftQualifier: '`',
        rightQualifier: '`'
      })
    ).toBe('SELECT * FROM `cc_ddl_mysql8`.`ddl_binary`;');

    expect(
      buildTableExportSelectSql({
        schema: 'app`db',
        table: 'ord`ers',
        leftQualifier: '`',
        rightQualifier: '`'
      })
    ).toBe('SELECT * FROM `app``db`.`ord``ers`;');

    expect(
      buildTableExportSelectSql({
        schema: 'public',
        table: 'user_orders',
        leftQualifier: '"',
        rightQualifier: '"'
      })
    ).toBe('SELECT * FROM "public"."user_orders";');

    expect(
      buildTableExportSelectSql({
        schema: 'HR"1',
        table: 'EMP"2',
        leftQualifier: '"',
        rightQualifier: '"'
      })
    ).toBe('SELECT * FROM "HR""1"."EMP""2";');

    expect(
      buildTableExportSelectSql({
        schema: 'dbo',
        table: 'fact]sales',
        leftQualifier: '[',
        rightQualifier: ']'
      })
    ).toBe('SELECT * FROM [dbo].[fact]]sales];');

    expect(
      buildTableExportSelectSql({
        schema: '',
        table: 'orders',
        leftQualifier: '`',
        rightQualifier: '`'
      })
    ).toBe('SELECT * FROM `orders`;');
  });

  it('resolves qualifiers from datasource settings with double-quote fallback', () => {
    const dsSettingDef = {
      MySQL: { constant: { leftQualifier: '`', rightQualifier: '`' } },
      SQLServer: { constant: { leftQualifier: '[', rightQualifier: ']' } },
      PostgreSQL: { constant: { leftQualifier: '"', rightQualifier: '"' } },
      Oracle: { constant: { leftQualifier: '"', rightQualifier: '"' } }
    };

    expect(resolveDialectQualifier(dsSettingDef, 'MySQL')).toEqual({ left: '`', right: '`' });
    expect(resolveDialectQualifier(dsSettingDef, 'SQLServer')).toEqual({ left: '[', right: ']' });
    expect(resolveDialectQualifier(dsSettingDef, 'PostgreSQL')).toEqual({ left: '"', right: '"' });
    expect(resolveDialectQualifier(dsSettingDef, 'Oracle')).toEqual({ left: '"', right: '"' });
    expect(resolveDialectQualifier(dsSettingDef, 'Unknown')).toEqual({ left: '"', right: '"' });
  });
});
