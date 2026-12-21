package com.github.kaban41k.syspro.compiler.ast.expr;

import com.github.kaban41k.syspro.compiler.common.Position;

public record IndexAccess(
        Position pos,
        Expr target,
        Expr index
) implements Expr {
}