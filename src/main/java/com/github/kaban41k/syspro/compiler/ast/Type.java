package com.github.kaban41k.syspro.compiler.ast;

public sealed interface Type permits Type.Primitive, Type.Named, Type.Array {

    Type INT8   = Primitive.INT8;
    Type INT16  = Primitive.INT16;
    Type INT32  = Primitive.INT32;
    Type INT64  = Primitive.INT64;
    Type BOOL   = Primitive.BOOL;
    Type STRING = Primitive.STRING;

    String text();
    default int bits() { return 0; }
    default boolean isInteger() { return false; }

    enum Primitive implements Type {
        INT8("Int8", 8),
        INT16("Int16", 16),
        INT32("Int32", 32),
        INT64("Int64", 64),
        BOOL("Bool", 1),
        STRING("String", 0);

        private final String text;
        private final int bits;

        Primitive(String text, int bits) {
            this.text = text;
            this.bits = bits;
        }

        @Override public String text() { return text; }
        @Override public int bits() { return bits; }
        @Override public boolean isInteger() {
            return this == INT8 || this == INT16 || this == INT32 || this == INT64;
        }
    }

    record Named(String name) implements Type {
        @Override public String text() { return name; }
    }

    record Array(Type elem, int size) implements Type {
        @Override public String text() { return elem.text() + "[" + size + "]"; }
    }
}