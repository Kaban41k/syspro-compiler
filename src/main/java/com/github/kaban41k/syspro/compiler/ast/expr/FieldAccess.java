package com.github.kaban41k.syspro.compiler.ast.expr;

import com.github.kaban41k.syspro.compiler.common.Position;

public record FieldAccess(
        Position pos,
        Expr target,
        String field
) implements Expr {
}