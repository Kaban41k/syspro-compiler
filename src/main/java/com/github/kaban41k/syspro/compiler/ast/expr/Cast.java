package com.github.kaban41k.syspro.compiler.ast.expr;

import com.github.kaban41k.syspro.compiler.ast.Type;
import com.github.kaban41k.syspro.compiler.common.Position;

public record Cast(
        Position pos,
        Type target,
        Expr operand
) implements Expr {
}