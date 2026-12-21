package com.github.kaban41k.syspro.compiler.parser;

import com.github.kaban41k.syspro.compiler.ast.*;
import com.github.kaban41k.syspro.compiler.ast.expr.*;
import com.github.kaban41k.syspro.compiler.ast.stmt.*;
import com.github.kaban41k.syspro.compiler.common.Position;
import com.github.kaban41k.syspro.compiler.token.Token;
import com.github.kaban41k.syspro.compiler.token.TokenKind;

import java.util.ArrayList;
import java.util.List;

public class Parser {

    private final List<Token> tokens;
    private final List<String> errors = new ArrayList<>();
    private int pos;

    public Parser(List<Token> tokens) {
        this.tokens = tokens;
        this.pos = 0;
    }

    public ProgramNode parse() {
        return parseProgram();
    }

    public List<String> errors() {
        return errors;
    }

    private Token peek() {
        return tokens.get(pos);
    }

    private Token peekAt(int n) {
        if (n < 0) {
            throw new IllegalArgumentException("n must be >= 0, got " + n);
        }
        return pos + n < tokens.size() ? tokens.get(pos + n) : tokens.getLast();
    }

    private Token step() {
        Token t = peek();
        if (t.kind() != TokenKind.EOF) {
            pos++;
        }
        return t;
    }

    private Token previous() {
        if (pos <= 0) {
            throw new IllegalArgumentException("pos must be > 0");
        }
        return tokens.get(pos - 1);
    }

    private boolean check(TokenKind kind) {
        return peek().kind() == kind;
    }

    private boolean matchStep(TokenKind... kinds) {
        for (TokenKind k : kinds) {
            if (check(k)) {
                step();
                return true;
            }
        }
        return false;
    }

    private Token expectStep(TokenKind kind) {
        if (!check(kind)) {
            Token t = peek();
            String value = "expected '" + kind + "', got '" + t.kind() + "' at " + t.pos().line() + ":" + t.pos().column();

            errors.add(value);

            return new Token(
                    TokenKind.ERROR,
                    value,
                    t.pos()
            );
        }

        return step();
    }

    private ParseException error(String msg) {
        return new ParseException(msg, peek().pos());
    }

    private Op toOp(Token t) {
        return switch (t.kind()) {
            case PLUS  -> Op.PLUS;
            case MINUS -> Op.MINUS;
            case MULT  -> Op.MULT;
            case DIV   -> Op.DIV;
            case EQ    -> Op.EQ;
            case NE    -> Op.NE;
            case LT    -> Op.LT;
            case GT    -> Op.GT;
            case LE    -> Op.LE;
            case GE    -> Op.GE;
            case AND   -> Op.AND;
            case OR    -> Op.OR;
            case NOT   -> Op.NOT;
            default    -> Op.UNEXPECTED;
        };
    }

    private ProgramNode parseProgram() {
        List<Node> body = new ArrayList<>();
        while (check(TokenKind.STRUCT)) {
            body.add(parseStructDecl());
        }
        boolean statementError = false;
        while (!check(TokenKind.EOF)) {
            if (check(TokenKind.EXTERN)) {
                body.add(parseExtern());
            } else if (check(TokenKind.DEF)) {
                body.add(parseFunc());
            } else {
                int startPos = pos;
                int errBefore = errors.size();
                body.add(parseStatement());
                if (errors.size() > errBefore) statementError = true;
                if (pos == startPos) step();
            }
        }
        Token end = body.isEmpty() ? peek() : previous();
        if (statementError) {
            return new ProgramNode(end.pos(), List.of());
        }
        return new ProgramNode(end.pos(), body);
    }

    private Stmt parseStatement() {
        if (check(TokenKind.RETURN))   return parseReturn();
        if (check(TokenKind.VAL) || check(TokenKind.VAR)) return parseDeclare();
        if (check(TokenKind.IF))       return parseIf();
        if (check(TokenKind.WHILE))    return parseWhile();
        if (check(TokenKind.BREAK))    return parseBreak();
        if (check(TokenKind.CONTINUE)) return parseContinue();
        if (check(TokenKind.LBRACE))   return parseBlock();

        Expr e = parseExpression();
        if (check(TokenKind.ASSIGN)) {
            step();
            Expr value = parseExpression();
            expectStep(TokenKind.SEMI);
            return new Assign(previous().pos(), e, value);
        }
        expectStep(TokenKind.SEMI);
        return new ExprStmt(previous().pos(), e);
    }

    private TopDecl parseExtern() {
        expectStep(TokenKind.EXTERN);
        expectStep(TokenKind.DEF);
        Token name = expectStep(TokenKind.IDENT);
        expectStep(TokenKind.LPAREN);
        List<Param> params = parseParamList();
        expectStep(TokenKind.RPAREN);
        Type retType = Type.INT64;
        if (check(TokenKind.COLON)) {
            step();
            retType = parseType();
        }
        expectStep(TokenKind.SEMI);
        return new ExternDecl(previous().pos(), name.value(), retType, params);
    }

    private TopDecl parseFunc() {
        expectStep(TokenKind.DEF);
        Token name = expectStep(TokenKind.IDENT);
        expectStep(TokenKind.LPAREN);
        List<Param> params = parseParamList();
        expectStep(TokenKind.RPAREN);
        Type retType = Type.INT64;
        if (check(TokenKind.COLON)) {
            step();
            retType = parseType();
        }
        Block body = parseBlock();
        return new FuncDecl(previous().pos(), name.value(), retType, params, body);
    }

    private Expr parsePrimary() {
        if (matchStep(TokenKind.STR)) {
            Token t = previous();
            return new StringLiteral(t.pos(), t.value());
        }
        if (matchStep(TokenKind.INT)) {
            Token t = previous();
            return new IntLiteral(t.pos(), Long.parseLong(t.value()));
        }
        if (matchStep(TokenKind.TRUE)) {
            return new BoolLiteral(previous().pos(), true);
        }
        if (matchStep(TokenKind.FALSE)) {
            return new BoolLiteral(previous().pos(), false);
        }
        if (matchStep(TokenKind.IDENT)) {
            Token t = previous();
            return new Ident(t.pos(), t.value());
        }
        if (matchStep(TokenKind.LPAREN)) {
            Expr e = parseExpression();
            expectStep(TokenKind.RPAREN);
            return e;
        }
        if (check(TokenKind.CAST)) {
            return parseCast();
        }
        String msg = "unexpected token '" + peek().kind() + "'";
        errors.add(msg);
        return new ErrorExpr(peek().pos(), msg);
    }

    private Expr parsePostfix() {
        Expr e = parsePrimary();
        while (true) {
            if (check(TokenKind.LPAREN) && e instanceof Ident ident) {
                step();
                List<Expr> args = new ArrayList<>();
                if (!check(TokenKind.RPAREN)) {
                    args.add(parseExpression());
                    while (matchStep(TokenKind.COMMA)) {
                        args.add(parseExpression());
                    }
                }
                expectStep(TokenKind.RPAREN);
                e = new Call(previous().pos(), ident, args);
            } else if (check(TokenKind.DOT)) {
                step();
                Token field = expectStep(TokenKind.IDENT);
                e = new FieldAccess(field.pos(), e, field.value());
            } else if (check(TokenKind.LBRACKET)) {
                step();
                Expr idx = parseExpression();
                expectStep(TokenKind.RBRACKET);
                e = new IndexAccess(previous().pos(), e, idx);
            } else {
                break;
            }
        }
        return e;
    }

    private TopDecl parseStructDecl() {
        expectStep(TokenKind.STRUCT);
        Token name = expectStep(TokenKind.IDENT);
        expectStep(TokenKind.LBRACE);
        List<FieldDecl> fields = new ArrayList<>();
        while (!check(TokenKind.RBRACE) && !check(TokenKind.EOF)) {
            int startPos = pos;
            fields.add(parseFieldDecl());
            if (pos == startPos) step();
        }
        expectStep(TokenKind.RBRACE);
        return new StructDecl(previous().pos(), name.value(), fields);
    }

    private FieldDecl parseFieldDecl() {
        Token name = expectStep(TokenKind.IDENT);
        expectStep(TokenKind.COLON);
        Type type = parseType();
        if (check(TokenKind.SEMI)) {
            step();
            return new FieldDecl(previous().pos(), name.value(), type);
        }
        errors.add("expected ';' at " + peek().pos().line() + ":" + peek().pos().column());
        Token errPos = peek();
        while (!check(TokenKind.SEMI) && !check(TokenKind.RBRACE) && !check(TokenKind.EOF)) {
            step();
        }
        if (check(TokenKind.SEMI)) step();
        return new FieldDecl(errPos.pos(), name.value(), type);
    }

    private Expr parseUnary() {
        if (matchStep(TokenKind.MINUS)) {
            Expr operand = parseUnary();
            return new Unary(previous().pos(), Op.MINUS, operand);
        }
        if (matchStep(TokenKind.NOT)) {
            Expr operand = parseUnary();
            return new Unary(previous().pos(), Op.NOT, operand);
        }
        return parsePostfix();
    }

    private Expr parseMult() {
        Expr left = parseUnary();

        while (matchStep(TokenKind.MULT, TokenKind.DIV)) {
            Token op = previous();
            Expr right = parseUnary();
            left = new BinOp(previous().pos(), toOp(op), left, right);
        }

        return left;
    }

    private Expr parseAdditive() {
        Expr left = parseMult();

        while (matchStep(TokenKind.PLUS, TokenKind.MINUS)) {
            Token op = previous();
            Expr right = parseMult();
            left = new BinOp(previous().pos(), toOp(op), left, right);
        }

        return left;
    }

    private Expr parseExpression() {
        return parseLogicalOr();
    }

    private Expr parseLogicalOr() {
        Expr left = parseLogicalAnd();

        while (matchStep(TokenKind.OR)) {
            Expr right = parseLogicalAnd();
            left = new BinOp(previous().pos(), Op.OR, left, right);
        }

        return left;
    }

    private Expr parseLogicalAnd() {
        Expr left = parseEquality();

        while (matchStep(TokenKind.AND)) {
            Expr right = parseEquality();
            left = new BinOp(previous().pos(), Op.AND, left, right);
        }

        return left;
    }

    private Expr parseEquality() {
        Expr left = parseRelational();

        while (matchStep(TokenKind.EQ, TokenKind.NE)) {
            Token op = previous();
            Expr right = parseRelational();
            left = new BinOp(previous().pos(), toOp(op), left, right);
        }

        return left;
    }

    private Expr parseRelational() {
        Expr left = parseAdditive();

        while (matchStep(TokenKind.LT, TokenKind.GT, TokenKind.LE, TokenKind.GE)) {
            Token op = previous();
            Expr right = parseAdditive();
            left = new BinOp(previous().pos(), toOp(op), left, right);
        }

        return left;
    }

    private Type parseType() {
        Type base = parseBaseType();
        while (check(TokenKind.LBRACKET)) {
            step();
            int size = 0;
            if (check(TokenKind.INT)) {
                size = Integer.parseInt(step().value());
            } else {
                errors.add("expected integer literal as array size at "
                        + peek().pos().line() + ":" + peek().pos().column());
            }
            expectStep(TokenKind.RBRACKET);
            base = new Type.Array(base, size);
        }
        return base;
    }

    private Type parseBaseType() {
        Token t = peek();
        Type ty = switch (t.kind()) {
            case INT8   -> Type.INT8;
            case INT16  -> Type.INT16;
            case INT32  -> Type.INT32;
            case INT64  -> Type.INT64;
            case BOOL   -> Type.BOOL;
            case STRING -> Type.STRING;
            case IDENT  -> new Type.Named(t.value());
            default     -> null;
        };
        if (ty == null) {
            errors.add("expected type, got '" + t.kind() + "' at "
                    + t.pos().line() + ":" + t.pos().column());
            return Type.INT64;
        }
        step();
        return ty;
    }

    private Expr parseCast() {
        expectStep(TokenKind.CAST);
        expectStep(TokenKind.LT);
        Type target = parseType();
        expectStep(TokenKind.GT);
        expectStep(TokenKind.LPAREN);
        Expr operand = parseExpression();
        Token close = expectStep(TokenKind.RPAREN);
        return new Cast(close.pos(), target, operand);
    }

    private Param parseParam() {
        Token name = expectStep(TokenKind.IDENT);
        Type type = Type.INT64;
        Position pos = name.pos();
        if (check(TokenKind.COLON)) {
            step();
            Token typeStart = peek();
            type = parseType();
            pos = typeStart.pos();
        }
        return new Param(pos, name.value(), type);
    }

    private List<Param> parseParamList() {
        List<Param> params = new ArrayList<>();
        if (check(TokenKind.RPAREN)) return params;
        params.add(parseParam());
        while (matchStep(TokenKind.COMMA)) {
            params.add(parseParam());
        }
        return params;
    }

    private Stmt parseReturn() {
        expectStep(TokenKind.RETURN);
        Expr value = parseExpression();
        expectStep(TokenKind.SEMI);

        return new Return(previous().pos(), value);
    }

    private Stmt parseDeclare() {
        Mut mut;
        if (check(TokenKind.VAL)) mut = Mut.VAL;
        else if (check(TokenKind.VAR)) mut = Mut.VAR;
        else throw error("expected VAL or VAR, got " + peek().kind());
        step();
        Token name = expectStep(TokenKind.IDENT);
        Type type = Type.INT64;
        if (check(TokenKind.COLON)) {
            step();
            type = parseType();
        } else if (mut == Mut.VAL || !check(TokenKind.ASSIGN)) {
            errors.add("missing type annotation at "
                    + peek().pos().line() + ":" + peek().pos().column());
        }

        Expr expr = null;
        if (matchStep(TokenKind.ASSIGN)) {
            expr = parseExpression();
        }
        expectStep(TokenKind.SEMI);

        return new Declare(previous().pos(), mut, type, name.value(), expr);
    }

    private Block parseBlock() {
        expectStep(TokenKind.LBRACE);
        List<Stmt> body = new ArrayList<>();

        while (!check(TokenKind.RBRACE) && !check(TokenKind.EOF)) {
            int startPos = pos;
            body.add(parseStatement());
            if (pos == startPos) step();
        }

        expectStep(TokenKind.RBRACE);
        return new Block(previous().pos(), body);
    }

    private Stmt parseIf() {
        expectStep(TokenKind.IF);
        Expr cond;
        if (!check(TokenKind.LPAREN)) {
            Token pos = peek();
            parseExpression();
            cond = new ErrorExpr(pos.pos(), "expected '('");
        } else {
            step();
            cond = parseExpression();
            expectStep(TokenKind.RPAREN);
        }
        Stmt thenBranch = parseStatement();
        Stmt elseBranch = null;
        if (matchStep(TokenKind.ELSE)) {
            elseBranch = parseStatement();
        }
        return new If(previous().pos(), cond, thenBranch, elseBranch);
    }

    private Stmt parseWhile() {
        expectStep(TokenKind.WHILE);
        Expr cond;
        if (!check(TokenKind.LPAREN)) {
            Token pos = peek();
            parseExpression();
            cond = new ErrorExpr(pos.pos(), "expected '('");
        } else {
            step();
            cond = parseExpression();
            expectStep(TokenKind.RPAREN);
        }
        Stmt body = parseStatement();
        return new While(previous().pos(), cond, body);
    }

    private Stmt parseBreak() {
        expectStep(TokenKind.BREAK);
        expectStep(TokenKind.SEMI);
        return new Break(previous().pos());
    }

    private Stmt parseContinue() {
        expectStep(TokenKind.CONTINUE);
        expectStep(TokenKind.SEMI);
        return new Continue(previous().pos());
    }
}