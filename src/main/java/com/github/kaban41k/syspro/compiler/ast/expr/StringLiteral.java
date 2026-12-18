package com.github.kaban41k.syspro.compiler.ast.expr;

import com.github.kaban41k.syspro.compiler.common.Position;

public record StringLiteral(
        Position pos, String value
) implements Expr {
}