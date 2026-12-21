package com.github.kaban41k.syspro.compiler.ast;

import com.github.kaban41k.syspro.compiler.ast.expr.*;
import com.github.kaban41k.syspro.compiler.ast.stmt.*;

public final class AstErrors {

    private AstErrors() {}

    public static boolean hasErrors(Node node) {
        return switch (node) {
            case ProgramNode p -> programHasErrors(p);
            case Declare d -> d.init() != null && hasErrors(d.init());
            case Return r      -> hasErrors(r.value());
            case Assign a      -> hasErrors(a.target()) || hasErrors(a.value());
            case ExprStmt e    -> hasErrors(e.value());
            case BinOp b       -> hasErrors(b.left()) || hasErrors(b.right());
            case Unary u       -> hasErrors(u.operand());
            case ErrorExpr ee  -> true;
            case Block b  -> b.body().stream().anyMatch(AstErrors::hasErrors);
            case If i     -> hasErrors(i.cond()) || hasErrors(i.thenBranch())
                    || (i.elseBranch() != null && hasErrors(i.elseBranch()));
            case While w  -> hasErrors(w.cond()) || hasErrors(w.body());
            case ExternDecl e -> e.params().stream().anyMatch(AstErrors::hasErrors);
            case FuncDecl f   -> f.params().stream().anyMatch(AstErrors::hasErrors)
                    || hasErrors(f.body());
            case Call c       -> hasErrors(c.callee())
                    || c.args().stream().anyMatch(AstErrors::hasErrors);
            case Cast c                -> hasErrors(c.operand());
            case StringLiteral ignored -> false;
            case Param ignored         -> false;
            case Break ignored         -> false;
            case Continue ignored      -> false;
            case BoolLiteral ignored   -> false;
            case StructDecl s -> s.fields().stream().anyMatch(AstErrors::hasErrors);
            case FieldDecl ignored -> false;
            case FieldAccess f -> hasErrors(f.target());
            case IndexAccess i -> hasErrors(i.target()) || hasErrors(i.index());
            default -> false;
        };
    }

    private static boolean programHasErrors(ProgramNode p) {
        return p.body().stream().anyMatch(AstErrors::hasErrors);
    }
}