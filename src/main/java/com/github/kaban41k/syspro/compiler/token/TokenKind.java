package com.github.kaban41k.syspro.compiler.token;

public enum TokenKind {
    // literals
    IDENT, INT, STR, TRUE, FALSE,

    // keywords
    VAL, VAR, RETURN,
    IF, ELSE,
    WHILE, BREAK, CONTINUE,
    DEF, EXTERN, STRUCT,
    INT8, INT16, INT32, INT64, BOOL, STRING, CAST,

    // operators
    PLUS, MINUS, MULT, DIV, ASSIGN,
    EQ, NE, LT, GT, LE, GE,
    AND, OR, NOT,

    // punctuation
    LPAREN, RPAREN,
    LBRACE, RBRACE,
    LBRACKET, RBRACKET,
    SEMI, COMMA, COLON, DOT,

    // special
    EOF, ERROR,
    UNFINISHED, SLCOMMENT, MLCOMMENT
}