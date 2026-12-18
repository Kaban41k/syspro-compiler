package com.github.kaban41k.syspro.compiler.ast;

public enum Type {
    INT8  ("Int8",   8),
    INT16 ("Int16", 16),
    INT32 ("Int32", 32),
    INT64 ("Int64", 64),
    BOOL  ("Bool",   1),
    STRING("String", 0);

    private final String text;
    private final int bits;

    Type(String text, int bits) {
        this.text = text;
        this.bits = bits;
    }

    public String text() { return text; }
    public int bits() { return bits; }

    public boolean isInteger() {
        return this == INT8 || this == INT16 || this == INT32 || this == INT64;
    }
}