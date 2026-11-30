package dev.relaylyrics.client.studio.script;

import java.util.List;
import java.util.Map;

/**
 * Immutable AST nodes and compiled script representation for LyricaScript.
 */
public final class ScriptAst {
    private ScriptAst() { }

    public record ParamDecl(String name, double defaultValue, double min, double max, int line, int column) {
        public ParamDecl {
            if (min > max) {
                double tmp = min;
                min = max;
                max = tmp;
            }
            defaultValue = Double.isFinite(defaultValue) ? Math.clamp(defaultValue, min, max) : min;
        }
    }

    public record CompiledLyricaScript(
            String source,
            List<Stmt> statements,
            Map<String, DefStmt> functions,
            boolean readsDynamicTime,
            boolean readsWorldEnvironment,
            dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram,
            dev.relaylyrics.client.studio.expression.ExpressionProgram expressionProgram,
            List<ParamDecl> params,
            List<dev.relaylyrics.client.studio.particles.ParticleSpec> particleSpecs,
            dev.relaylyrics.client.studio.reactive.WorldReactiveConfig worldReactive) {
        public CompiledLyricaScript {
            source = source == null ? "" : source;
            statements = statements == null ? List.of() : List.copyOf(statements);
            functions = functions == null ? Map.of() : Map.copyOf(functions);
            animationProgram = animationProgram == null
                    ? dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY
                    : animationProgram;
            expressionProgram = expressionProgram == null
                    ? dev.relaylyrics.client.studio.expression.ExpressionProgram.EMPTY
                    : expressionProgram;
            params = params == null ? List.of() : List.copyOf(params);
            particleSpecs = particleSpecs == null ? List.of() : List.copyOf(particleSpecs);
            worldReactive = worldReactive == null
                    ? dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY
                    : worldReactive;
        }

        public boolean usesParticles() { return !particleSpecs.isEmpty(); }
        public boolean usesWorldReactive() { return worldReactive.isActive(); }

        public CompiledLyricaScript(
                String source,
                List<Stmt> statements,
                Map<String, DefStmt> functions,
                boolean readsDynamicTime,
                boolean readsWorldEnvironment,
                dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram,
                dev.relaylyrics.client.studio.expression.ExpressionProgram expressionProgram,
                List<ParamDecl> params) {
            this(source, statements, functions, readsDynamicTime, readsWorldEnvironment,
                    animationProgram, expressionProgram, params,
                    List.of(), dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY);
        }

        public CompiledLyricaScript(
                String source,
                List<Stmt> statements,
                Map<String, DefStmt> functions,
                boolean readsDynamicTime,
                boolean readsWorldEnvironment,
                dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram,
                dev.relaylyrics.client.studio.expression.ExpressionProgram expressionProgram) {
            this(source, statements, functions, readsDynamicTime, readsWorldEnvironment,
                    animationProgram, expressionProgram, List.of());
        }

        public CompiledLyricaScript(
                String source,
                List<Stmt> statements,
                Map<String, DefStmt> functions,
                boolean readsDynamicTime,
                boolean readsWorldEnvironment,
                dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram animationProgram) {
            this(source, statements, functions, readsDynamicTime, readsWorldEnvironment,
                    animationProgram, dev.relaylyrics.client.studio.expression.ExpressionProgram.EMPTY, List.of());
        }

        public CompiledLyricaScript(
                String source,
                List<Stmt> statements,
                Map<String, DefStmt> functions,
                boolean readsDynamicTime,
                boolean readsWorldEnvironment) {
            this(source, statements, functions, readsDynamicTime, readsWorldEnvironment,
                    dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY,
                    dev.relaylyrics.client.studio.expression.ExpressionProgram.EMPTY, List.of());
        }

        public CompiledLyricaScript(
                String source,
                List<Stmt> statements,
                Map<String, DefStmt> functions,
                boolean readsDynamicTime) {
            this(source, statements, functions, readsDynamicTime, false,
                    dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY,
                    dev.relaylyrics.client.studio.expression.ExpressionProgram.EMPTY, List.of());
        }
    }

    public sealed interface Stmt permits
            AssignStmt, PropAssignStmt, IfStmt, ForStmt, DefStmt, ReturnStmt, ExprStmt, PassStmt,
            StageBlockStmt, SequenceBlockStmt, LayerBlockStmt, ParticlesBlockStmt, ParamStmt {
        int line();
        int column();
    }

    public record ParamStmt(ParamDecl decl, int line, int column) implements Stmt { }

    public record ParticlesBlockStmt(String name, List<Stmt> body, int line, int column) implements Stmt {
        public ParticlesBlockStmt {
            name = name == null ? "particles" : name;
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record LayerBlockStmt(String name, List<Stmt> body, int line, int column) implements Stmt {
        public LayerBlockStmt {
            name = name == null ? "layer" : name;
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record ForStmt(String varName, Expr iterable, List<Stmt> body, int line, int column) implements Stmt {
        public ForStmt {
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record StageBlockStmt(
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope scope,
            List<Stmt> body,
            String musicEvent,
            int line,
            int column) implements Stmt {
        public StageBlockStmt {
            body = body == null ? List.of() : List.copyOf(body);
            musicEvent = musicEvent == null ? "" : musicEvent;
        }

        public StageBlockStmt(
                dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
                dev.relaylyrics.client.studio.animation.AnimationModels.Scope scope,
                List<Stmt> body,
                int line,
                int column) {
            this(stage, scope, body, "", line, column);
        }
    }

    public record SequenceBlockStmt(
            boolean parallel,
            List<Stmt> body,
            int line,
            int column) implements Stmt {
        public SequenceBlockStmt {
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record AssignStmt(String name, Expr value, boolean isConst, int line, int column) implements Stmt { }

    public record PropAssignStmt(String target, String property, Expr value, int line, int column) implements Stmt { }

    public record Branch(Expr condition, List<Stmt> body, int line, int column) {
        public Branch {
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record IfStmt(List<Branch> branches, List<Stmt> elseBody, int line, int column) implements Stmt {
        public IfStmt {
            branches = branches == null ? List.of() : List.copyOf(branches);
            elseBody = elseBody == null ? List.of() : List.copyOf(elseBody);
        }
    }

    public record DefStmt(String name, List<String> params, List<Stmt> body, int line, int column) implements Stmt {
        public DefStmt {
            params = params == null ? List.of() : List.copyOf(params);
            body = body == null ? List.of() : List.copyOf(body);
        }
    }

    public record ReturnStmt(Expr value, int line, int column) implements Stmt { }

    public record ExprStmt(Expr expr, int line, int column) implements Stmt { }

    public record PassStmt(int line, int column) implements Stmt { }

    public sealed interface Expr permits
            LiteralExpr, VarExpr, ListExpr, IndexExpr, PropExpr, UnaryExpr, BinaryExpr, CallExpr, MethodCallExpr {
        int line();
        int column();
    }

    public record LiteralExpr(ScriptValue value, int line, int column) implements Expr { }

    public record VarExpr(String name, int line, int column) implements Expr { }

    public record ListExpr(List<Expr> elements, int line, int column) implements Expr {
        public ListExpr {
            elements = elements == null ? List.of() : List.copyOf(elements);
        }
    }

    public record IndexExpr(Expr target, Expr index, int line, int column) implements Expr { }

    public record PropExpr(Expr target, String property, int line, int column) implements Expr { }

    public enum UnaryOp { NEG, POS, NOT }

    public record UnaryExpr(UnaryOp op, Expr operand, int line, int column) implements Expr { }

    public enum BinaryOp {
        ADD, SUB, MUL, DIV, MOD,
        EQ, NEQ, LT, LTE, GT, GTE,
        AND, OR
    }

    public record BinaryExpr(Expr left, BinaryOp op, Expr right, int line, int column) implements Expr { }

    public record CallExpr(String name, List<Expr> args, Map<String, Expr> namedArgs, int line, int column) implements Expr {
        public CallExpr {
            args = args == null ? List.of() : List.copyOf(args);
            namedArgs = namedArgs == null ? Map.of() : Map.copyOf(namedArgs);
        }

        public CallExpr(String name, List<Expr> args, int line, int column) {
            this(name, args, Map.of(), line, column);
        }
    }

    public record MethodCallExpr(
            Expr target,
            String method,
            List<Expr> args,
            Map<String, Expr> namedArgs,
            int line,
            int column) implements Expr {
        public MethodCallExpr {
            args = args == null ? List.of() : List.copyOf(args);
            namedArgs = namedArgs == null ? Map.of() : Map.copyOf(namedArgs);
        }
    }
}
