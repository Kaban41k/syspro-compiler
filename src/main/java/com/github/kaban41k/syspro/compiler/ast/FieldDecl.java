package com.github.kaban41k.syspro.compiler.ast;

import com.github.kaban41k.syspro.compiler.common.Position;

public record FieldDecl(
        Position pos,
        String name,
        Type type
) implements Node {
}