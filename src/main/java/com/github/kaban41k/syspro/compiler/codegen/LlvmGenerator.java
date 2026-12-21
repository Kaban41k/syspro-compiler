package com.github.kaban41k.syspro.compiler.codegen;

import com.github.kaban41k.syspro.compiler.ast.*;
import com.github.kaban41k.syspro.compiler.ast.expr.*;
import com.github.kaban41k.syspro.compiler.ast.stmt.*;

import java.util.*;

public class LlvmGenerator {

    private final StringBuilder out = new StringBuilder();
    private final StringBuilder globals = new StringBuilder();
    private final StringBuilder types = new StringBuilder();
    private final StringBuilder declares = new StringBuilder();
    private final Map<String, LocalInfo> locals = new HashMap<>();
    private final Set<String> usedNames = new HashSet<>();
    private final Deque<LoopCtx> loops = new ArrayDeque<>();
    private final Map<String, FuncSig> functionSigs = new HashMap<>();
    private final Map<String, StructDecl> structs = new LinkedHashMap<>();
    private final Set<String> emittedDeclares = new HashSet<>();
    private final Map<String, String> stringGlobals = new LinkedHashMap<>();
    private final Set<String> usedBuiltins = new LinkedHashSet<>();
    private int labelCounter = 0;
    private int stringCounter = 0;
    private int nameCounter = 0;
    private String currentBlock = "entry";
    private boolean terminated = false;
    private boolean needsStrcmp = false;
    private Type currentReturnType = Type.INT64;

    private record LoopCtx(String breakLabel, String continueLabel) {}
    private record LocalInfo(String addr, Type type) {}
    private record FuncSig(Type returnType, List<Type> paramTypes) {}
    private record Val(String repr, Type type) {}
    private record LValue(String ptr, Type type) {}

    public String generate(ProgramNode program) {
        for (Node d : program.body()) {
            if (d instanceof StructDecl s) {
                structs.put(s.name(), s);
                emitStructType(s);
            }
        }
        for (Node d : program.body()) {
            if (d instanceof ExternDecl e) {
                List<Type> pt = new ArrayList<>();
                for (Param p : e.params()) pt.add(p.type());
                functionSigs.put(e.name(), new FuncSig(e.returnType(), pt));
                emitExternDecl(e);
            } else if (d instanceof FuncDecl f) {
                List<Type> pt = new ArrayList<>();
                for (Param p : f.params()) pt.add(p.type());
                functionSigs.put(f.name(), new FuncSig(f.returnType(), pt));
            }
        }

        StringBuilder funcs = new StringBuilder();
        for (Node d : program.body()) {
            if (d instanceof FuncDecl f) {
                if (funcs.length() > 0) funcs.append("\n");
                funcs.append(genFuncDecl(f));
            }
        }

        StringBuilder result = new StringBuilder();
        result.append("; ModuleID = 'spl'\n");
        result.append("source_filename = \"spl\"\n");
        result.append("target datalayout = \"e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-f80:128-n8:16:32:64-S128\"\n");
        result.append("target triple = \"x86_64-unknown-linux-gnu\"\n\n");

        if (stringCounter > 0) {
            result.append(globals);
            result.append("\n");
        }

        if (types.length() > 0) {
            result.append(types);
            result.append("\n");
        }

        boolean needDeclSep = false;
        if (declares.length() > 0) {
            result.append(declares);
            needDeclSep = true;
        }
        if (needsStrcmp && !emittedDeclares.contains("strcmp")) {
            result.append("declare i32 @strcmp(ptr, ptr)\n");
            needDeclSep = true;
        }
        for (String b : usedBuiltins) {
            if (b.equals("print_string")) {
                result.append("declare i64 @print_string(ptr)\n");
                needDeclSep = true;
            }
            if (b.equals("println_string")) {
                result.append("declare i64 @println_string(ptr)\n");
                needDeclSep = true;
            }
        }
        if (needDeclSep) result.append("\n");

        result.append(funcs);
        return result.toString();
    }

    private void emitStructType(StructDecl s) {
        types.append("%").append(s.name()).append(" = type { ");
        for (int i = 0; i < s.fields().size(); i++) {
            if (i > 0) types.append(", ");
            types.append(llvmType(s.fields().get(i).type()));
        }
        types.append(" }\n");
    }

    private void emitExternDecl(ExternDecl e) {
        declares.append("declare ").append(llvmType(e.returnType()))
                .append(" @").append(e.name()).append("(");
        for (int i = 0; i < e.params().size(); i++) {
            if (i > 0) declares.append(", ");
            declares.append(llvmType(e.params().get(i).type()));
        }
        declares.append(")\n");
        emittedDeclares.add(e.name());
    }

    private String llvmType(Type t) {
        return switch (t) {
            case Type.Primitive p -> switch (p) {
                case INT8 -> "i8";
                case INT16 -> "i16";
                case INT32 -> "i32";
                case INT64 -> "i64";
                case BOOL -> "i1";
                case STRING -> "ptr";
            };
            case Type.Named n -> "%" + n.name();
            case Type.Array a -> "[" + a.size() + " x " + llvmType(a.elem()) + "]";
        };
    }

    private int alignOf(Type t) {
        return switch (t) {
            case Type.Primitive p -> switch (p) {
                case INT8, BOOL -> 1;
                case INT16 -> 2;
                case INT32 -> 4;
                case INT64, STRING -> 8;
            };
            case Type.Named n -> {
                StructDecl s = structs.get(n.name());
                int max = 1;
                if (s != null) {
                    for (FieldDecl f : s.fields()) {
                        max = Math.max(max, alignOf(f.type()));
                    }
                }
                yield max;
            }
            case Type.Array a -> alignOf(a.elem());
        };
    }

    private String genFuncDecl(FuncDecl f) {
        resetForFunction();
        currentReturnType = f.returnType();
        out.setLength(0);

        out.append("define ").append(llvmType(f.returnType()))
                .append(" @").append(f.name()).append("(");
        for (int i = 0; i < f.params().size(); i++) {
            if (i > 0) out.append(", ");
            Param p = f.params().get(i);
            out.append(llvmType(p.type())).append(" %").append(i);
        }
        out.append(") {\nentry:\n");

        for (int i = 0; i < f.params().size(); i++) {
            Param p = f.params().get(i);
            String argName = "%" + i;
            String addr = uniqueName(p.name());
            String ty = llvmType(p.type());
            int al = alignOf(p.type());
            emit(addr + " = alloca " + ty + ", align " + al);
            emit("store " + ty + " " + argName + ", ptr " + addr + ", align " + al);
            locals.put(p.name(), new LocalInfo(addr, p.type()));
        }

        genStmt(f.body());

        if (!terminated) {
            emit("ret " + llvmType(f.returnType()) + " " + defaultReturn(f.returnType()));
        }
        out.append("}\n");

        String s = out.toString();
        out.setLength(0);
        return s;
    }

    private String defaultReturn(Type t) {
        if (t == Type.BOOL) return "false";
        if (t == Type.STRING) return "null";
        if (t.isInteger()) return "0";
        return "zeroinitializer";
    }

    private void resetForFunction() {
        locals.clear();
        usedNames.clear();
        loops.clear();
        labelCounter = 0;
        nameCounter = 0;
        currentBlock = "entry";
        terminated = false;
    }

    private void emit(String line) {
        out.append("  ").append(line).append("\n");
    }

    private void emitLabel(String label) {
        out.append(label).append(":\n");
        currentBlock = label;
        terminated = false;
    }

    private String newLabel(String base) {
        return base + "." + (labelCounter++);
    }

    private String uniqueName(String base) {
        String name = "%" + base;
        if (usedNames.add(name)) return name;
        nameCounter++;
        while (!usedNames.add("%" + base + nameCounter)) nameCounter++;
        return "%" + base + nameCounter;
    }

    private void genStmt(Stmt s) {
        switch (s) {
            case Declare d -> {
                String addr = uniqueName(d.name());
                String ty = llvmType(d.type());
                int al = alignOf(d.type());
                emit(addr + " = alloca " + ty + ", align " + al);
                if (d.init() != null) {
                    Val val = genExpr(d.init(), d.type());
                    emit("store " + ty + " " + val.repr() + ", ptr " + addr + ", align " + al);
                } else {
                    emit("store " + ty + " zeroinitializer, ptr " + addr + ", align " + al);
                }
                locals.put(d.name(), new LocalInfo(addr, d.type()));
            }
            case Assign a -> {
                LValue lv = genLvalue(a.target());
                Val val = genExpr(a.value(), lv.type());
                String ty = llvmType(lv.type());
                int al = alignOf(lv.type());
                emit("store " + ty + " " + val.repr() + ", ptr " + lv.ptr() + ", align " + al);
            }
            case Return r -> {
                Val val = genExpr(r.value(), currentReturnType);
                emit("ret " + llvmType(currentReturnType) + " " + val.repr());
                terminated = true;
            }
            case ExprStmt e -> genExpr(e.value(), null);
            case Block b -> {
                Map<String, LocalInfo> saved = new HashMap<>(locals);
                for (Stmt st : b.body()) {
                    if (terminated) break;
                    genStmt(st);
                }
                locals.clear();
                locals.putAll(saved);
            }
            case If i -> genIf(i);
            case While w -> genWhile(w);
            case Break b -> {
                if (loops.isEmpty()) throw new IllegalStateException("break outside loop");
                emit("br label %" + loops.peek().breakLabel());
                terminated = true;
            }
            case Continue c -> {
                if (loops.isEmpty()) throw new IllegalStateException("continue outside loop");
                emit("br label %" + loops.peek().continueLabel());
                terminated = true;
            }
        }
    }

    private LValue genLvalue(Expr e) {
        return switch (e) {
            case Ident id -> {
                LocalInfo info = locals.get(id.name());
                Objects.requireNonNull(info, "undeclared variable: " + id.name());
                yield new LValue(info.addr(), info.type());
            }
            case FieldAccess f -> {
                LValue base = genLvalue(f.target());
                if (!(base.type() instanceof Type.Named n)) {
                    throw new IllegalStateException("field access on non-struct type: " + base.type().text());
                }
                StructDecl s = structs.get(n.name());
                if (s == null) throw new IllegalStateException("unknown struct: " + n.name());
                int idx = fieldIndex(s, f.field());
                String gep = uniqueName("fieldaddr");
                emit(gep + " = getelementptr inbounds nuw " + llvmType(base.type())
                        + ", ptr " + base.ptr() + ", i32 0, i32 " + idx);
                yield new LValue(gep, s.fields().get(idx).type());
            }
            case IndexAccess i -> {
                LValue base = genLvalue(i.target());
                if (!(base.type() instanceof Type.Array arr)) {
                    throw new IllegalStateException("index on non-array type: " + base.type().text());
                }
                Val idxVal = genExpr(i.index(), Type.INT64);
                String gep = uniqueName("subsaddr");
                emit(gep + " = getelementptr " + llvmType(base.type())
                        + ", ptr " + base.ptr() + ", i32 0, i64 " + idxVal.repr());
                yield new LValue(gep, arr.elem());
            }
            default -> throw new IllegalStateException("not an lvalue: " + e);
        };
    }

    private int fieldIndex(StructDecl s, String name) {
        for (int i = 0; i < s.fields().size(); i++) {
            if (s.fields().get(i).name().equals(name)) return i;
        }
        throw new IllegalStateException("no field '" + name + "' in struct " + s.name());
    }

    private void genIf(If i) {
        Val cond = genExpr(i.cond(), Type.BOOL);
        String thenLabel = newLabel("if.then");
        String endLabel = newLabel("if.end");
        String elseLabel = i.elseBranch() != null ? newLabel("if.else") : null;

        if (elseLabel != null) {
            emit("br i1 " + cond.repr() + ", label %" + thenLabel + ", label %" + elseLabel);
        } else {
            emit("br i1 " + cond.repr() + ", label %" + thenLabel + ", label %" + endLabel);
        }
        terminated = true;

        emitLabel(thenLabel);
        genStmt(i.thenBranch());
        boolean thenTerm = terminated;
        if (!thenTerm) emit("br label %" + endLabel);

        boolean elseTerm = true;
        if (elseLabel != null) {
            emitLabel(elseLabel);
            genStmt(i.elseBranch());
            elseTerm = terminated;
            if (!elseTerm) emit("br label %" + endLabel);
        }

        if (thenTerm && elseTerm && elseLabel != null) {
            terminated = true;
            return;
        }
        emitLabel(endLabel);
    }

    private void genWhile(While w) {
        String headLabel = newLabel("while.head");
        String bodyLabel = newLabel("while.body");
        String exitLabel = newLabel("while.exit");

        emit("br label %" + headLabel);
        terminated = true;

        emitLabel(headLabel);
        Val cond = genExpr(w.cond(), Type.BOOL);
        emit("br i1 " + cond.repr() + ", label %" + bodyLabel + ", label %" + exitLabel);
        terminated = true;

        emitLabel(bodyLabel);
        loops.push(new LoopCtx(exitLabel, headLabel));
        genStmt(w.body());
        loops.pop();
        if (!terminated) emit("br label %" + headLabel);
        terminated = true;

        emitLabel(exitLabel);
    }

    private Val genExpr(Expr e, Type expected) {
        return switch (e) {
            case IntLiteral il -> {
                Type ty = (expected != null && expected.isInteger()) ? expected : Type.INT64;
                yield new Val(String.valueOf(il.value()), ty);
            }
            case BoolLiteral bl -> new Val(bl.value() ? "true" : "false", Type.BOOL);
            case StringLiteral sl -> new Val(stringGlobal(sl.value()), Type.STRING);
            case Ident id -> {
                LValue lv = genLvalue(id);
                String name = uniqueName(id.name());
                String ty = llvmType(lv.type());
                int al = alignOf(lv.type());
                emit(name + " = load " + ty + ", ptr " + lv.ptr() + ", align " + al);
                yield new Val(name, lv.type());
            }
            case FieldAccess f -> {
                LValue lv = genLvalue(f);
                String name = uniqueName("fieldtmp");
                String ty = llvmType(lv.type());
                int al = alignOf(lv.type());
                emit(name + " = load " + ty + ", ptr " + lv.ptr() + ", align " + al);
                yield new Val(name, lv.type());
            }
            case IndexAccess i -> {
                LValue lv = genLvalue(i);
                String name = uniqueName("substmp");
                String ty = llvmType(lv.type());
                int al = alignOf(lv.type());
                emit(name + " = load " + ty + ", ptr " + lv.ptr() + ", align " + al);
                yield new Val(name, lv.type());
            }
            case BinOp b -> genBinOp(b, expected);
            case Unary u -> genUnary(u);
            case Call c -> genCall(c);
            case Cast c -> genCast(c);
            case ErrorExpr ee -> throw new IllegalStateException("codegen on error: " + ee.message());
        };
    }

    private Val genBinOp(BinOp b, Type expected) {
        Op op = b.op();
        if (op == Op.AND) return genAndOr(b, true);
        if (op == Op.OR)  return genAndOr(b, false);

        Val l = genExpr(b.left(), expected);
        Val r = genExpr(b.right(), expected);

        if (op == Op.EQ || op == Op.NE || op == Op.LT || op == Op.GT
                || op == Op.LE || op == Op.GE) {
            if (l.type() == Type.STRING) {
                needsStrcmp = true;
                String cmp = uniqueName("strcmp");
                emit(cmp + " = call i32 @strcmp(ptr " + l.repr() + ", ptr " + r.repr() + ")");
                String irOp = op == Op.EQ ? "eq" : "ne";
                String result = uniqueName("cmptmp");
                emit(result + " = icmp " + irOp + " i32 " + cmp + ", 0");
                return new Val(result, Type.BOOL);
            }
            Type ty = l.type();
            String lty = llvmType(ty);
            String cmpOp = switch (op) {
                case EQ -> "eq"; case NE -> "ne";
                case LT -> "slt"; case GT -> "sgt";
                case LE -> "sle"; case GE -> "sge";
                default -> throw new IllegalStateException("bad cmp: " + op);
            };
            String result = uniqueName("cmptmp");
            emit(result + " = icmp " + cmpOp + " " + lty + " " + l.repr() + ", " + r.repr());
            return new Val(result, Type.BOOL);
        }

        Type ty = (expected != null && expected.isInteger()) ? expected : l.type();
        String lty = llvmType(ty);
        String irOp = switch (op) {
            case PLUS -> "add"; case MINUS -> "sub";
            case MULT -> "mul"; case DIV -> "sdiv";
            default -> throw new IllegalStateException("bad op: " + op);
        };
        String name = uniqueName("arithtmp");
        emit(name + " = " + irOp + " " + lty + " " + l.repr() + ", " + r.repr());
        return new Val(name, ty);
    }

    private Val genAndOr(BinOp b, boolean isAnd) {
        Val l = genExpr(b.left(), Type.BOOL);
        String fromBlock = currentBlock;
        String rhsLabel = newLabel(isAnd ? "and.rhs" : "or.rhs");
        String endLabel = newLabel(isAnd ? "and.end" : "or.end");

        if (isAnd) {
            emit("br i1 " + l.repr() + ", label %" + rhsLabel + ", label %" + endLabel);
        } else {
            emit("br i1 " + l.repr() + ", label %" + endLabel + ", label %" + rhsLabel);
        }
        terminated = true;

        emitLabel(rhsLabel);
        Val r = genExpr(b.right(), Type.BOOL);
        emit("br label %" + endLabel);
        terminated = true;

        emitLabel(endLabel);
        String phi = uniqueName(isAnd ? "andtmp" : "ortmp");
        String shortVal = isAnd ? "false" : "true";
        emit(phi + " = phi i1 [ " + shortVal + ", %" + fromBlock
                + " ], [ " + r.repr() + ", %" + rhsLabel + " ]");
        return new Val(phi, Type.BOOL);
    }

    private Val genUnary(Unary u) {
        if (u.op() == Op.MINUS) {
            Val v = genExpr(u.operand(), null);
            String name = uniqueName("neg");
            emit(name + " = sub " + llvmType(v.type()) + " 0, " + v.repr());
            return new Val(name, v.type());
        }
        if (u.op() == Op.NOT) {
            Val v = genExpr(u.operand(), Type.BOOL);
            String name = uniqueName("not");
            emit(name + " = xor i1 " + v.repr() + ", true");
            return new Val(name, Type.BOOL);
        }
        throw new IllegalStateException("bad unary: " + u.op());
    }

    private Val genCall(Call c) {
        String callee = c.callee().name();
        FuncSig sig = functionSigs.get(callee);
        if (sig == null && (callee.equals("print_string") || callee.equals("println_string"))) {
            sig = new FuncSig(Type.INT64, List.of(Type.STRING));
            usedBuiltins.add(callee);
        }

        List<Val> args = new ArrayList<>();
        for (int i = 0; i < c.args().size(); i++) {
            Type expected = (sig != null && i < sig.paramTypes().size())
                    ? sig.paramTypes().get(i) : null;
            args.add(genExpr(c.args().get(i), expected));
        }

        Type ret = sig != null ? sig.returnType() : Type.INT64;
        String name = uniqueName("calltmp");
        StringBuilder sb = new StringBuilder();
        sb.append(name).append(" = call ").append(llvmType(ret))
                .append(" @").append(callee).append("(");
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append(llvmType(args.get(i).type())).append(" ").append(args.get(i).repr());
        }
        sb.append(")");
        emit(sb.toString());
        return new Val(name, ret);
    }

    private Val genCast(Cast c) {
        Val inner = genExpr(c.operand(), null);
        Type from = inner.type();
        Type to = c.target();
        if (from == to) return new Val(inner.repr(), to);

        if (from.isInteger() && to.isInteger()) {
            String name = uniqueName("cast");
            if (from.bits() < to.bits()) {
                emit(name + " = sext " + llvmType(from) + " " + inner.repr()
                        + " to " + llvmType(to));
            } else {
                emit(name + " = trunc " + llvmType(from) + " " + inner.repr()
                        + " to " + llvmType(to));
            }
            return new Val(name, to);
        }
        if (from == Type.BOOL && to.isInteger()) {
            String name = uniqueName("cast");
            emit(name + " = zext i1 " + inner.repr() + " to " + llvmType(to));
            return new Val(name, to);
        }
        if (from.isInteger() && to == Type.BOOL) {
            String name = uniqueName("cast");
            emit(name + " = icmp ne " + llvmType(from) + " " + inner.repr() + ", 0");
            return new Val(name, to);
        }
        throw new IllegalStateException("unsupported cast: " + from + " -> " + to);
    }

    private String stringGlobal(String value) {
        String existing = stringGlobals.get(value);
        if (existing != null) return existing;
        String name = "@.str." + stringCounter++;
        StringBuilder escaped = new StringBuilder();
        int byteCount = 0;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\')       escaped.append("\\5C");
            else if (c == '"')   escaped.append("\\22");
            else if (c == '\n')  escaped.append("\\0A");
            else if (c == '\t')  escaped.append("\\09");
            else if (c >= 32 && c < 127) escaped.append(c);
            else escaped.append(String.format("\\%02X", (int) c));
            byteCount++;
        }
        escaped.append("\\00");
        byteCount++;
        globals.append(name).append(" = private constant [").append(byteCount)
                .append(" x i8] c\"").append(escaped).append("\"\n");
        stringGlobals.put(value, name);
        return name;
    }
}