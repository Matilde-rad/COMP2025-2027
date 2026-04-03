grammar Javamm;

@header {
    package pt.up.fe.comp2026;
}

CLASS : 'class' ;
INT : 'int' ;
STATIC : 'static' ;
RETURN : 'return' ;
PACKAGE: 'package';
IMPORT: 'import';
PUBLIC: 'public';
PRIVATE: 'private';
PROTECTED: 'protected';
EXTENDS: 'extends';
BOOLEAN: 'boolean';
VOID: 'void';
IF: 'if';
ELSE: 'else';
WHILE: 'while';
DO: 'do';
FOR: 'for';
NEW: 'new';
THIS: 'this';
TRUE: 'true';
FALSE: 'false';

INTEGER : '0' | [1-9][0-9]* ;
ID : [a-zA-Z_$][a-zA-Z0-9_$]* ;

WS : [ \t\n\r\f]+ -> skip ;

SINGLE_COMMENT: '//' ~[\r\n]*-> skip;
BLOCK_COMMENT : '/*' .*? '*/' -> skip;

program
    : packageDecl importDecl* classNode=classDecl EOF
    ;

importDecl:
    IMPORT path+=ID '.' path+=ID ('.' path+=ID)* ';'
;

//package is mandatory
packageDecl
    : PACKAGE path += ID ('.' path +=ID)* ';'
    ;

classDecl
    : CLASS name=ID (EXTENDS superName=ID)?
        '{'
        classMember*
        '}'
    ;

classMember
    : fieldDecl
    | methodDecl
    ;

fieldDecl
    : typeNode = type name=ID ('=' expr)? ';'
    ;

varDecl
    : typeNode = type name=ID ';'
    ;

param
    : typeNode = type name=ID
;

type locals[int arrayDepth=0]
    : name = (INT|BOOLEAN|VOID|ID) ('[' ']' {$arrayDepth++;})*
    ;

methodDecl locals[boolean isStatic=false]
    : (visibility=(PUBLIC | PRIVATE | PROTECTED))? (STATIC {$isStatic=true;})?
        returnType = type name=ID
        '(' (param (',' param)*)? ')'
        '{' varDecl* stmt* '}'
    ;

stmt
    : var=expr '=' expr ';' #AssignStmt //
    | RETURN expr? ';' #ReturnStmt //
    | IF '(' expr ')' thenStmt=stmt ELSE elseStmt=stmt #IfElseStmt //
    | IF '(' expr ')' thenStmt=stmt #IfStmt //
    | WHILE '(' expr ')' stmt #WhileStmt //
    | DO stmt WHILE '(' expr ')' ';' #DoWhileStmt //
    | FOR '(' init=forClause ';' condition=forConditionClause ';' update=forClause ')' stmt #ForStmt //
    | '{' stmt* '}' #BlockStmt //
    | expr ';' #ExprStmt //
    ;

forClause
    : forClauseExpr #ForExpr //
    | #ForEmpty //
    ;

forConditionClause
    : expr #ForConditionExpr //
    | #ForConditionEmpty //
    ;

forClauseExpr
    : target=expr '=' value=expr #ForAssignExpr //
    | expr #ForValueExpr //
    ;

expr
    : '(' expr ')' #ParenthesisExpr //
    | expr '[' expr ']' #ArrayAccessExpr //
    | expr '.' 'length' #LengthExpr //
    | caller=expr '.' name=ID '(' (expr (',' expr)*)? ')' #CallExpr //
    | expr '.' name=ID #FieldAccessExpr //
    | NEW INT arrayDimension arrayDimension* #NewIntArrayExpr //
    | NEW INT '[' ']' arrayInitializer #NewIntArrayInitializerExpr //
    | NEW name = ID '(' (expr (',' expr)*)? ')' #NewObjectExpr //
    | name=ID '(' (expr (',' expr)*)? ')' #ImplicitCallExpr //
    | op= ('!' | '+' | '-' | '++' | '--') expr #UnaryExpr //
    | expr op= ('*' | '/' | '%') expr #BinaryExpr //
    | expr op= ('+' | '-') expr #BinaryExpr //
    | expr op= ('<' | '>' | '<=' | '>=') expr #BinaryExpr //
    | expr op= ('==' | '!=') expr #BinaryExpr //
    | expr op= '&&' expr #BinaryExpr //
    | expr op= '||' expr #BinaryExpr //
    | value=INTEGER #IntegerLiteral //
    | value=TRUE #BooleanLiteral //
    | value=FALSE #BooleanLiteral //
    | THIS #ThisExpr //
    | name=ID #VarRefExpr //
    ;

arrayDimension
    : '[' expr ']' #SizedDimension //
    | '[' ']' #EmptyDimension //
    ;

arrayInitializer
    : '{' (expr (',' expr)*)? '}'
    ;



