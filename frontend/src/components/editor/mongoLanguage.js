export const mongoLanguage = {
  configuration: {
    comments: {
      lineComment: '//',
      blockComment: ['/*', '*/']
    },
    brackets: [
      ['{', '}'],
      ['[', ']'],
      ['(', ')']
    ],
    autoClosingPairs: [
      { open: '{', close: '}' },
      { open: '[', close: ']' },
      { open: '(', close: ')' },
      { open: '"', close: '"' },
      { open: "'", close: "'" }
    ]
  },
  tokens: {
    ignoreCase: false,
    keywords: [
      'db',
      'use',
      'show',
      'getCollection',
      'find',
      'findOne',
      'findOneAndUpdate',
      'findOneAndReplace',
      'findOneAndDelete',
      'insertOne',
      'insertMany',
      'updateOne',
      'updateMany',
      'replaceOne',
      'deleteOne',
      'deleteMany',
      'bulkWrite',
      'aggregate',
      'count',
      'countDocuments',
      'estimatedDocumentCount',
      'distinct',
      'sort',
      'limit',
      'skip',
      'project',
      'explain',
      'hint',
      'comment',
      'createCollection',
      'createIndex',
      'dropIndex',
      'getIndexes',
      'drop',
      'runCommand',
      'ObjectId',
      'ISODate',
      'NumberInt',
      'NumberLong',
      'NumberDecimal',
      'Timestamp',
      'BinData',
      'UUID',
      'RegExp',
      'true',
      'false',
      'null'
    ],
    tokenizer: {
      root: [
        [/\/\/.*$/, 'comment'],
        [/\/\*/, 'comment', '@comment'],
        [/"\$[a-zA-Z0-9_]+"(?=\s*:)/, 'keyword'],
        [/"([^"\\]|\\.)*"(?=\s*:)/, 'attribute.name'],
        [/"([^"\\]|\\.)*$/, 'string.invalid'],
        [/'([^'\\]|\\.)*$/, 'string.invalid'],
        [/"/, 'string', '@doubleString'],
        [/'/, 'string', '@singleString'],
        [/\$[a-zA-Z_][\w]*/, 'keyword'],
        [/[a-zA-Z_][\w$]*/, { cases: { '@keywords': 'keyword', '@default': 'identifier' } }],
        [/[{}()[\]]/, '@brackets'],
        [/[;,.:]/, 'delimiter'],
        [/-?\d+\.\d+([eE][+-]?\d+)?/, 'number.float'],
        [/-?\d+/, 'number']
      ],
      comment: [
        [/[^*/]+/, 'comment'],
        [/\*\//, 'comment', '@pop'],
        [/[*/]/, 'comment']
      ],
      doubleString: [
        [/[^\\"]+/, 'string'],
        [/\\./, 'string.escape'],
        [/"/, 'string', '@pop']
      ],
      singleString: [
        [/[^\\']+/, 'string'],
        [/\\./, 'string.escape'],
        [/'/, 'string', '@pop']
      ]
    }
  }
};
