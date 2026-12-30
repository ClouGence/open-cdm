import { formatSqlFileSize, validateSqlFiles } from '../../src/components/function/sqlFileUpload';

function sqlFile(name, size) {
  return { name, size };
}

describe('SQL file upload helpers', () => {
  it('rejects multiple SQL files', () => {
    const first = sqlFile('first.sql', 128);
    const second = sqlFile('second.sql', 256);

    expect(validateSqlFiles([first, second], { maxMegaByte: 20 })).toEqual({
      files: [],
      errorKey: 'ticket-sql-single-file-only'
    });
  });

  it('rejects non-SQL, empty and oversized files', () => {
    expect(validateSqlFiles([sqlFile('notes.txt', 1)])).toMatchObject({ errorKey: 'ticket-sql-only-sql' });
    expect(validateSqlFiles([sqlFile('empty.sql', 0)])).toMatchObject({ errorKey: 'sql-wen-jian-nei-rong-wei-kong' });
    expect(validateSqlFiles([sqlFile('large.sql', 2 * 1024 * 1024)], { maxMegaByte: 1 })).toEqual({
      files: [],
      errorKey: 'ticket-sql-upload-limit',
      errorParams: { size: 1 }
    });
  });

  it('accepts exactly 64 MB by default and respects a lower configured limit', () => {
    const limit = 64 * 1024 * 1024;
    const file = sqlFile('limit.sql', limit);
    expect(validateSqlFiles([file])).toEqual({ files: [file] });
    expect(validateSqlFiles([sqlFile('large.sql', limit + 1)])).toMatchObject({
      errorKey: 'ticket-sql-upload-limit',
      errorParams: { size: 64 }
    });
    expect(validateSqlFiles([file], { maxMegaByte: 20 })).toMatchObject({ errorParams: { size: 20 } });
  });

  it('formats selected file sizes consistently', () => {
    expect(formatSqlFileSize(12)).toBe('12 B');
    expect(formatSqlFileSize(1536)).toBe('1.5 KB');
    expect(formatSqlFileSize(1572864)).toBe('1.5 MB');
  });
});
