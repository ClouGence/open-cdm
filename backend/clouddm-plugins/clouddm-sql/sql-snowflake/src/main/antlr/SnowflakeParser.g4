parser grammar SnowflakeParser;
options { tokenVocab = SnowflakeLexer; }

// Strict statement grammar used by analysis and governance visitors.
statementRoot: statement SEMI? EOF;

statement
    : query
    | insertStatement
    | updateStatement
    | deleteStatement
    | mergeStatement
    | createStatement
    | alterStatement
    | dropStatement
    | undropStatement
    | truncateStatement
    | commentStatement
    | copyIntoStatement
    | stageFileStatement
    | callStatement
    | executeImmediateStatement
    | useStatement
    | showStatement
    | describeStatement
    | transactionStatement
    | sessionVarStatement
    | grantStatement
    | revokeStatement
    | explainStatement
    | scriptingBlock
    ;

// ---------------------------------------------------------------------------
// Queries
// ---------------------------------------------------------------------------
query
    : withClause? queryTerm (setOperator queryTerm)* orderByClause? limitClause?
    ;

withClause
    : WITH RECURSIVE? cte (COMMA cte)*
    ;

cte
    : identifier columnNames? AS LPAREN query RPAREN
    ;

setOperator
    : (UNION | INTERSECT | EXCEPT | MINUS) (ALL | DISTINCT)? (BY NAME)?
    ;

queryTerm
    : selectQuery
    | LPAREN query RPAREN
    ;

selectQuery
    : SELECT (TOP INTEGER)? (DISTINCT | ALL)? (TOP INTEGER)? selectItem (COMMA selectItem)*
      intoClause?
      fromClause?
      whereClause?
      groupByClause?
      havingClause?
      qualifyClause?
      windowClause?
    ;

selectItem
    : STAR starModifier*
    | qualifiedName DOT STAR starModifier*
    | expression (AS? identifier)?
    ;

starModifier
    : EXCLUDE (identifier | LPAREN identifier (COMMA identifier)* RPAREN)
    | RENAME (LPAREN renameItem (COMMA renameItem)* RPAREN | renameItem)
    | REPLACE LPAREN expression AS identifier (COMMA expression AS identifier)* RPAREN
    ;

renameItem
    : identifier AS identifier
    ;

intoClause
    : INTO bindTarget (COMMA bindTarget)*
    ;

bindTarget
    : COLON identifier
    | identifier
    ;

fromClause
    : FROM tableSource (COMMA tableSource)*
    ;

tableSource
    : tablePrimary joinClause*
    ;

tablePrimary
    : LATERAL? tableFunctionCall alias? columnNames?
    | LATERAL? LPAREN query RPAREN alias? columnNames?
    | stageRef (LPAREN namedArg (COMMA namedArg)* RPAREN)? alias?
    | qualifiedName timeTravelClause? sampleClause? alias? columnNames?
    ;

tableFunctionCall
    : TABLE LPAREN (functionCall | expression) RPAREN
    | FLATTEN LPAREN (namedArg (COMMA namedArg)* | expression (COMMA expression)*)? RPAREN
    | RESULT_SCAN LPAREN (expression (COMMA expression)*)? RPAREN
    | GENERATOR LPAREN (namedArg (COMMA namedArg)*)? RPAREN
    | IDENTIFIER LPAREN expression RPAREN
    ;

// Adjacent tokens only so stage paths stop cleanly before whitespace-separated SQL clauses.
stageRef
    : AT_SIGN stagePathAtom ({ _input.LT(1).getStartIndex() == _input.LT(-1).getStopIndex() + 1 }? stagePathAtom)*
    ;

stagePathAtom
    : ~(SEMI | LPAREN | RPAREN | COMMA | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;

timeTravelClause
    : (AT | BEFORE) LPAREN identifier FAT_ARROW expression RPAREN
    | CHANGES LPAREN identifier FAT_ARROW expression (COMMA identifier FAT_ARROW expression)* RPAREN
    ;

sampleClause
    : (SAMPLE | TABLESAMPLE) identifier? LPAREN expression ROWS? RPAREN
    ;

alias
    : AS? identifier
    ;

joinClause
    : ((NATURAL? (INNER | (LEFT | RIGHT | FULL) OUTER?) | ASOF) JOIN tablePrimary (ON expression | USING columnNames)?
      | CROSS JOIN tablePrimary)
    ;

whereClause: WHERE expression;
groupByClause: GROUP BY (ALL | expression (COMMA expression)*);
havingClause: HAVING expression;
qualifyClause: QUALIFY expression;
windowClause: WINDOW identifier AS LPAREN windowSpec RPAREN (COMMA identifier AS LPAREN windowSpec RPAREN)*;
orderByClause: ORDER BY orderItem (COMMA orderItem)*;
orderItem: expression (ASC | DESC)? (NULLS (FIRST | LAST))?;

limitClause
    : LIMIT (INTEGER | NULL | STRING) (OFFSET INTEGER | FROM INTEGER)?
    | FETCH (FIRST | NEXT) INTEGER? (ROW | ROWS) ONLY
    ;

// ---------------------------------------------------------------------------
// DML
// ---------------------------------------------------------------------------
insertStatement
    : INSERT OVERWRITE? INTO qualifiedName columnNames? (valuesClause | query)
    | INSERT (ALL | FIRST) (WHEN expression THEN (INTO qualifiedName columnNames? (valuesClause)?)+ | ELSE (INTO qualifiedName columnNames? (valuesClause)?)+ | (INTO qualifiedName columnNames? (valuesClause)?)+) query
    ;

valuesClause: VALUES valueRow (COMMA valueRow)*;
valueRow: LPAREN expression (COMMA expression)* RPAREN;

updateStatement
    : UPDATE qualifiedName alias? SET assignment (COMMA assignment)* fromClause? whereClause?
    ;

assignment: qualifiedName EQ expression;

deleteStatement
    : DELETE FROM qualifiedName alias? (USING tableSource (COMMA tableSource)*)? whereClause?
    ;

mergeStatement
    : MERGE INTO qualifiedName alias? USING tablePrimary ON expression mergeClause+
    ;

mergeClause
    : WHEN MATCHED (AND expression)? THEN (UPDATE SET assignment (COMMA assignment)* | DELETE)
    | WHEN NOT MATCHED (AND expression)? THEN INSERT columnNames? VALUES valueRow
    ;

// ---------------------------------------------------------------------------
// DDL
// ---------------------------------------------------------------------------
createStatement
    : createTable
    | createView
    | createDatabase
    | createSchema
    | createSequence
    | createRoutine
    | createOtherObject
    ;

createTable
    : CREATE (OR REPLACE)? (LOCAL | GLOBAL)? (TEMP | TEMPORARY | VOLATILE | TRANSIENT | EXTERNAL | HYBRID | DYNAMIC | ICEBERG | EVENT)*
      TABLE (IF NOT EXISTS)? qualifiedName
      (CLONE qualifiedName timeTravelClause?
      | (LPAREN tableElement (COMMA tableElement)* RPAREN)? tableOption* (AS query)?
      | LIKE qualifiedName)
      tableOption*
    ;

tableElement
    : tableConstraint
    | columnDefinition
    ;

columnDefinition
    : identifier dataType columnOption*
    ;

columnOption
    : NOT? NULL
    | DEFAULT expression
    | (AUTOINCREMENT | IDENTITY) (LPAREN INTEGER COMMA INTEGER RPAREN | START EQ? INTEGER INCREMENT EQ? INTEGER)?
    | AS LPAREN expression RPAREN
    | PRIMARY KEY
    | UNIQUE
    | REFERENCES qualifiedName columnNames?
    | COLLATE STRING
    | COMMENT STRING
    | WITH? MASKING POLICY qualifiedName (USING columnNames)?
    | WITH? TAG LPAREN tagAssignment (COMMA tagAssignment)* RPAREN
    ;

tagAssignment
    : qualifiedName EQ STRING
    ;

tableConstraint
    : (CONSTRAINT identifier)?
      (PRIMARY KEY columnNames
      | UNIQUE columnNames
      | FOREIGN KEY columnNames REFERENCES qualifiedName columnNames
      | CHECK LPAREN expression RPAREN)
    ;

tableOption
    : COMMENT EQ? STRING
    | CLUSTER BY LPAREN expression (COMMA expression)* RPAREN
    | COPY GRANTS
    | opaqueOptionToken+
    ;

opaqueOptionToken
    : ~(SEMI | LPAREN | RPAREN | AS | CLONE | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    | LPAREN opaqueOptionContent* RPAREN
    ;

opaqueOptionContent
    : ~(LPAREN | RPAREN | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    | LPAREN opaqueOptionContent* RPAREN
    ;

createView
    : CREATE (OR REPLACE)? SECURE? RECURSIVE? MATERIALIZED? VIEW (IF NOT EXISTS)? qualifiedName columnNames?
      viewOption* AS query
    ;

viewOption
    : COMMENT EQ? STRING
    | COPY GRANTS
    ;

createDatabase
    : CREATE (OR REPLACE)? TRANSIENT? DATABASE (IF NOT EXISTS)? qualifiedName
      (CLONE qualifiedName timeTravelClause? | FROM SHARE qualifiedName)?
      opaqueClauseItem*
    ;

createSchema
    : CREATE (OR REPLACE)? TRANSIENT? SCHEMA (IF NOT EXISTS)? qualifiedName
      (CLONE qualifiedName timeTravelClause?)?
      opaqueClauseItem*
    ;

createSequence
    : CREATE (OR REPLACE)? SEQUENCE (IF NOT EXISTS)? qualifiedName opaqueClauseItem*
    ;

createRoutine
    : CREATE (OR REPLACE)? SECURE? (TEMP | TEMPORARY)? (FUNCTION | PROCEDURE) (IF NOT EXISTS)?
      qualifiedName LPAREN routineParamList? RPAREN
      (RETURNS (TABLE LPAREN columnDefinition (COMMA columnDefinition)* RPAREN | dataType))?
      routineBodyItem*
    ;

routineParamList
    : routineParam (COMMA routineParam)*
    ;

routineParam
    : identifier dataType (DEFAULT expression)?
    ;

routineBodyItem
    : splitBlock
    | AS (STRING | DOLLAR_STRING | splitBlock)
    | ~(SEMI | BEGIN | END | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;

createOtherObject
    : CREATE (OR REPLACE)? (TEMP | TEMPORARY | TRANSIENT | EXTERNAL | SECURE)*
      (STAGE | STREAM | TASK | PIPE | FILE FORMAT | MASKING? POLICY | TAG | USER | ROLE | WAREHOUSE | SHARE | INTEGRATION)
      (IF NOT EXISTS)? qualifiedName opaqueClauseItem*
    ;

alterStatement
    : ALTER (TABLE | VIEW | MATERIALIZED VIEW | DATABASE | SCHEMA | SEQUENCE | FUNCTION | PROCEDURE
            | WAREHOUSE | USER | ROLE | SESSION | ACCOUNT | STAGE | STREAM | TASK | PIPE | FILE FORMAT | POLICY | TAG)
      (IF EXISTS)? qualifiedName?
      (RENAME TO renameTarget=qualifiedName | SWAP WITH swapTarget=qualifiedName)?
      opaqueClauseItem*
    ;

dropStatement
    : DROP (TABLE | VIEW | MATERIALIZED VIEW | DATABASE | SCHEMA | SEQUENCE | FUNCTION | PROCEDURE
           | WAREHOUSE | USER | ROLE | STAGE | STREAM | TASK | PIPE | FILE FORMAT | POLICY | TAG)
      (IF EXISTS)? qualifiedName (LPAREN dataTypeList? RPAREN)? (CASCADE | RESTRICT)?
    ;

undropStatement
    : UNDROP (TABLE | SCHEMA | DATABASE | TAG) qualifiedName
    ;

truncateStatement
    : TRUNCATE TABLE? (IF EXISTS)? qualifiedName
    ;

commentStatement
    : COMMENT (IF EXISTS)? ON (TABLE | VIEW | COLUMN | DATABASE | SCHEMA | SEQUENCE | FUNCTION | PROCEDURE | WAREHOUSE | USER | ROLE | STAGE | STREAM | TASK | PIPE | FILE FORMAT | POLICY | TAG)
      qualifiedName (LPAREN dataTypeList? RPAREN)? IS STRING
    ;

// ---------------------------------------------------------------------------
// Data Transfer, Stage Files, Calls, Dynamic SQL, Session, Security, Explain
// ---------------------------------------------------------------------------
copyIntoStatement
    : COPY INTO (stageRef | STRING | qualifiedName) FROM (stageRef | STRING | LPAREN query RPAREN | qualifiedName) opaqueClauseItem*
    ;

stageFileStatement
    : (PUT | GET | REMOVE | RM | LIST | LS) opaqueClauseItem+
    ;

callStatement
    : CALL qualifiedName LPAREN (namedArg (COMMA namedArg)* | expression (COMMA expression)*)? RPAREN
    ;

executeImmediateStatement
    : EXECUTE IMMEDIATE (STRING | DOLLAR_STRING | expression) opaqueClauseItem*
    ;

useStatement
    : USE (DATABASE | SCHEMA | WAREHOUSE | ROLE | SECONDARY ROLES) opaqueClauseItem+
    ;

showStatement
    : SHOW opaqueClauseItem+
    ;

describeStatement
    : (DESCRIBE | DESC) opaqueClauseItem+
    ;

transactionStatement
    : BEGIN (WORK | TRANSACTION (NAME identifier)? | NAME identifier)?
    | START TRANSACTION (NAME identifier)?
    | COMMIT WORK?
    | ROLLBACK WORK?
    ;

sessionVarStatement
    : SET opaqueClauseItem+
    | UNSET opaqueClauseItem+
    ;

grantStatement
    : GRANT opaqueClauseItem+
    ;

revokeStatement
    : REVOKE opaqueClauseItem+
    ;

explainStatement
    : EXPLAIN (USING (TABULAR | JSON | TEXT))? statement
    ;

scriptingBlock
    : (DECLARE (splitBlockStatement SEMI)+)? splitBlock
    ;

opaqueClauseItem
    : splitParentheses
    | splitBlock
    | ~(SEMI | LPAREN | RPAREN | BEGIN | END | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;

// ---------------------------------------------------------------------------
// Expressions & Identifiers
// ---------------------------------------------------------------------------
expression: orExpression;
orExpression: andExpression (OR andExpression)*;
andExpression: notExpression (AND notExpression)*;
notExpression: NOT notExpression | predicate;

predicate
    : additiveExpression
      ( (EQ | NE | LT | LE | GT | GE) (ANY | ALL | SOME)? additiveExpression
      | IS NOT? (NULL | TRUE | FALSE | DISTINCT FROM additiveExpression)
      | NOT? BETWEEN additiveExpression AND additiveExpression
      | NOT? IN LPAREN (query | expression (COMMA expression)*) RPAREN
      | NOT? (LIKE | ILIKE | RLIKE | REGEXP) additiveExpression (ESCAPE additiveExpression)?
      )?
    ;

additiveExpression
    : multiplicativeExpression ((PLUS | MINUS_OP | CONCAT) multiplicativeExpression)*
    ;

multiplicativeExpression
    : unaryExpression ((STAR | DIV | MOD) unaryExpression)*
    ;

unaryExpression
    : (PLUS | MINUS_OP)* postfixExpression
    ;

postfixExpression
    : primary
      ( DOUBLE_COLON dataType
      | COLON pathSegment
      | LBRACKET expression RBRACKET
      | DOT identifier
      )*
    ;

pathSegment
    : identifier
    | STRING
    | QUOTED_IDENTIFIER
    ;

primary
    : literal
    | parameterMarker
    | dollarIdent
    | contextFunction
    | castExpression
    | functionCall
    | qualifiedName
    | LPAREN (query | expression (COMMA expression)*) RPAREN
    | LBRACKET (expression (COMMA expression)*)? RBRACKET
    | EXISTS LPAREN query RPAREN
    | CASE expression? (WHEN expression THEN expression)+ (ELSE expression)? END
    ;

castExpression
    : (CAST | TRY_CAST) LPAREN expression AS dataType RPAREN
    ;

contextFunction
    : CURRENT_USER | CURRENT_ROLE | CURRENT_DATABASE | CURRENT_SCHEMA | CURRENT_WAREHOUSE
    | CURRENT_ACCOUNT | CURRENT_SESSION | CURRENT_VERSION | CURRENT_DATE | CURRENT_TIME | CURRENT_TIMESTAMP
    ;

functionCall
    : qualifiedName LPAREN
      ( (DISTINCT | ALL)? (STAR | namedArg (COMMA namedArg)* | expression (COMMA expression)*) )?
      (ORDER BY orderItem (COMMA orderItem)*)?
      RPAREN
      (WITHIN GROUP LPAREN orderByClause RPAREN)?
      (OVER (identifier | LPAREN windowSpec RPAREN))?
    ;

windowSpec
    : (PARTITION BY expression (COMMA expression)*)?
      orderByClause?
      frameClause?
    ;

frameClause
    : (ROWS | identifier) BETWEEN expression AND expression
    | (ROWS | identifier) expression
    ;

namedArg
    : identifier FAT_ARROW expression
    ;

parameterMarker: QUESTION | COLON identifier;
dollarIdent: DOLLAR_IDENT;
literal: STRING | DOLLAR_STRING | INTEGER | DECIMAL | NULL | TRUE | FALSE | DEFAULT;

dataTypeList: dataType (COMMA dataType)*;
dataType
    : identifier (LPAREN dataTypeArg (COMMA dataTypeArg)* RPAREN)?
    ;

dataTypeArg
    : INTEGER | identifier | dataType
    ;

columnNames: LPAREN identifier (COMMA identifier)* RPAREN;

// Supports 1-part (t), 2-part (s.t), 3-part (db.s.t), and Snowflake omitted-schema (db..t).
qualifiedName
    : identifier (DOT DOT identifier | DOT identifier (DOT identifier)?)?
    ;

identifier
    : WORD | QUOTED_IDENTIFIER | contextFunction
    | ACCOUNT | ACTION | ADD | ALTER | ASOF | AT | AUTOINCREMENT | BEFORE | BREAK | CALL | CASCADE
    | CHANGES | CLONE | CLUSTER | COLLATE | COLUMN | COLUMNS | COMMENT | COMMIT | CONNECT | CONTINUE
    | COPY | CURRENT | DATA | DATABASE | DATABASES | DECLARE | DESC | DESCRIBE | DO | DYNAMIC | ESCAPE
    | EVENT | EXCEPTION | EXCLUDE | EXECUTE | EXPLAIN | EXTERNAL | FETCH | FILE | FIRST | FLATTEN
    | FORCE | FORMAT | FORMATS | FUNCTION | FUNCTIONS | GENERATOR | GET | GLOBAL | GRANT | GRANTS | HYBRID
    | ICEBERG | IDENTIFIER | IDENTITY | IF | IMMEDIATE | INCREMENT | INDEX | INTEGRATION | JSON | KEY
    | KEYS | LANGUAGE | LAST | LATERAL | LET | LIMIT | LIST | LOCAL | LOOP | LS | MASKING
    | MATCH_RECOGNIZE | MATCHED | MATERIALIZED | MERGE | NAME | NEXT | NO | NULLS | OBJECT | OFFSET
    | ONLY | OPTION | OVERWRITE | OWNERSHIP | PARAMETER | PARAMETERS | PARTITION | PIPE | PIPES | PIVOT
    | POLICY | PRIOR | PRIVILEGES | PROCEDURE | PROCEDURES | PUT | QUALIFY | RAISE | RECURSIVE | REGEXP
    | REMOVE | RENAME | REPEAT | REPLACE | RESTRICT | RESULT_SCAN | RETURN | RETURNS | REVOKE | RLIKE
    | RM | ROLE | ROLES | ROLLBACK | ROW | ROWS | SAMPLE | SCHEMA | SCHEMAS | SECONDARY | SECURE
    | SECURITY | SEQUENCE | SEQUENCES | SESSION | SET | SHARE | SHARES | SHOW | STAGE | STAGES | START
    | STREAM | STREAMS | SWAP | SYSTEM | TABLE | TABLES | TABLESAMPLE | TABULAR | TAG | TASK | TASKS
    | TEMP | TEMPORARY | TEXT | TO | TOP | TRANSACTION | TRANSIENT | TRUNCATE | TRY_CAST | TYPE
    | UNDROP | UNPIVOT | UNSET | UNTIL | USE | USER | USERS | VIEW | VIEWS | VOLATILE | WAREHOUSE
    | WAREHOUSES | WHILE | WINDOW | WITHIN | WORK
    ;

// ---------------------------------------------------------------------------
// Structural script splitting (editor & batch splitter)
// ---------------------------------------------------------------------------
splitRoot: (splitStatement SEMI? | SEMI)* EOF;

splitStatement
    : splitTransactionBegin
    | splitDeclareBlock
    | splitItem+
    ;

// Snowflake BEGIN [TRANSACTION | WORK] [NAME ...] is a single-statement tx start, NOT a Scripting block.
splitTransactionBegin
    : BEGIN (WORK | TRANSACTION (NAME identifier)? | NAME identifier)? {_input.LA(1) == SEMI || _input.LA(1) == EOF}?
    ;

// Snowflake Scripting anonymous blocks may start with DECLARE ...; BEGIN ... END;
splitDeclareBlock
    : DECLARE (splitBlockStatement SEMI)+ splitBlock
    ;

splitItem
    : splitParentheses
    | splitCase
    | splitBlock
    | splitAtom
    ;

splitParentheses: LPAREN splitItem* RPAREN;

splitAtom
    : ~(SEMI | LPAREN | RPAREN | BEGIN | END | CASE | ELSEIF | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;

splitCase: CASE splitCaseItem+ END;
splitCaseItem: splitParentheses | splitCase | splitAtom;

splitBlock
    : BEGIN splitBody (EXCEPTION splitExceptionHandler+)? END {
        int next = _input.LA(1);
        if (next == IF || next == WHILE || next == LOOP || next == CASE || next == FOR || next == REPEAT) {
            notifyErrorListeners("Unexpected control-flow qualifier after END of BEGIN block");
        }
    }
    ;

splitExceptionHandler
    : WHEN splitCondition THEN splitBody
    ;

splitBody: (splitBlockStatement SEMI)*;

splitBlockStatement
    : splitBlock
    | splitIf
    | splitWhile
    | splitFor
    | splitLoop
    | splitRepeat
    | splitBodyHead splitItem*
    ;

splitBodyHead
    : splitParentheses
    | ~(SEMI | LPAREN | RPAREN | BEGIN | END | CASE | IF | THEN | ELSEIF | ELSE | FOR | WHILE | LOOP | REPEAT | UNTIL | EXCEPTION
        | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;

splitIf: IF splitCondition THEN splitBody (ELSEIF splitCondition THEN splitBody)* (ELSE splitBody)? END IF;
splitWhile: WHILE splitCondition DO splitBody END WHILE;
splitFor: FOR splitCondition DO splitBody END FOR;
splitLoop: LOOP splitBody END LOOP;
splitRepeat: REPEAT splitBody UNTIL splitCondition END REPEAT;

splitCondition: (splitParentheses | splitCase | splitConditionAtom)+;
splitConditionAtom
    : ~(SEMI | LPAREN | RPAREN | BEGIN | END | CASE | THEN | ELSEIF | ELSE | DO | UNTIL | EXCEPTION
        | INVALID_CHARACTER | UNTERMINATED_COMMENT | UNTERMINATED_DOLLAR_STRING)
    ;
