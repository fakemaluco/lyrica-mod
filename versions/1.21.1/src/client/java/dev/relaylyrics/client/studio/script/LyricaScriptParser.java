package dev.relaylyrics.client.studio.script;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Recursive-descent parser and pre-compiler for LyricaScript.
 * Produces an immutable {@link ScriptAst.CompiledLyricaScript} once on Apply,
 * never during per-frame rendering.
 */
public final class LyricaScriptParser {
    public static final int MAX_SOURCE_LENGTH = 65_536;
    public static final int MAX_STATEMENTS = 512;
    public static final int MAX_FUNCTIONS = 32;
    public static final int MAX_NESTING_DEPTH = 32;

    private static final Set<String> RESERVED_CONTEXTS = Set.of(
            "word", "previous", "next", "line", "song", "words", "world", "player", "camera");
    private static final Set<String> WORLD_FUNCTIONS = Set.of(
            "block_at", "light_at", "sky_light_at", "block_light_at", "biome_at",
            "is_empty", "find_empty_space", "find_matching_space", "find_surface",
            "align_to_wall", "snap_to_block", "avoid_collision", "face_player",
            "face_camera", "is_visible");

    private static final Set<String> CLOCK_PROPERTIES = Set.of(
            "time", "progress", "age", "state", "fill_progress", "ground_available", "ground_supported", "ground_height",
            "ground_clearance", "ground_transitioning", "player_flying", "player_on_ground", "sky_mode",
            "landing_lift", "landing_impact", "landing_squash");
    private static final Set<String> CLOCK_VARIABLES = Set.of(
            "time", "age", "progress", "delta_time", "beat_available", "audio_available");
    private static final Set<String> CLOCK_CALLS = Set.of(
            "fill_progress", "has_beat", "has_bpm", "has_audio", "has_section",
            "beat", "beat_accumulator", "frequency_split", "beat_phase", "bpm", "audio_intensity", "bass", "mid", "treble",
            "smooth_audio", "beat_index", "bar_index", "is_downbeat", "next_beat",
            "prev_beat", "onset", "vocal_intensity", "music_section", "envelope");

    private final List<ScriptToken> tokens;
    private int pos;
    private int statementCount;
    private int nestingDepth;
    private boolean insideFunction;
    private boolean readsDynamicTime;
    private boolean readsWorldEnvironment;
    private final Map<String, ScriptAst.DefStmt> functions = new LinkedHashMap<>();
    private final List<ScriptAst.ParamDecl> params = new ArrayList<>();

    private LyricaScriptParser(List<ScriptToken> tokens) {
        this.tokens = tokens;
    }

    public static ScriptAst.CompiledLyricaScript compile(String source) {
        if (source != null && source.length() > MAX_SOURCE_LENGTH)
            throw new LyricaScriptException(LyricaScriptException.Kind.SANDBOX,1,1,"Script excede "+MAX_SOURCE_LENGTH+" caracteres");
        List<ScriptToken> tokens = LyricaScriptLexer.tokenize(source);
        LyricaScriptParser parser = new LyricaScriptParser(tokens);
        List<ScriptAst.Stmt> statements = parser.parseProgram();
        var animProgram = compileAnimationProgram(statements);
        var exprProgram = dev.relaylyrics.client.studio.expression.ExpressionProgram.compile(statements);
        var particleSpecs = compileParticleSpecs(statements);
        var worldReactive = compileWorldReactive(statements);
        return new ScriptAst.CompiledLyricaScript(
                source == null ? "" : source,
                statements,
                parser.functions,
                parser.readsDynamicTime,
                parser.readsWorldEnvironment,
                animProgram,
                exprProgram,
                parser.params,
                particleSpecs,
                worldReactive);
    }

    private List<ScriptAst.Stmt> parseProgram() {
        List<ScriptAst.Stmt> stmts = new ArrayList<>();
        skipNewlines();
        while (!check(ScriptToken.Type.EOF)) {
            stmts.add(parseStatement());
            skipNewlines();
        }
        return stmts;
    }

    private ScriptAst.Stmt parseStatement() {
        if (++statementCount > MAX_STATEMENTS) {
            ScriptToken cur = peek();
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, cur.line(), cur.column(),
                    "Script excede o limite de " + MAX_STATEMENTS + " instruções");
        }
        ScriptToken tok = peek();
        return switch (tok.type()) {
            case IF -> parseIf();
            case FOR -> parseFor();
            case DEF -> parseDef();
            case CONST -> parseConst();
            case PARAM -> parseParam();
            case LAYER -> parseLayerBlock();
            case PARTICLES -> parseParticlesBlock();
            case RETURN -> parseReturn();
            case ON_ENTER -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER, null, "");
            case ON_ACTIVE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ACTIVE, null, "");
            case ON_IDLE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.IDLE, null, "");
            case ON_EXIT -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT, null, "");
            case ON_LINE_ENTER -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, "");
            case ON_WORD_ENTER -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_WORD_ACTIVE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ACTIVE,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_WORD_END -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_LINE_EXIT -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, "");
            case ON_CHAR_ENTER -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ENTER,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR, "");
            case ON_CHAR_EXIT -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR, "");
            case ON_GROUND_IMPACT -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "ground_impact");
            case ON_BEAT -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.BEAT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_BAR -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.BAR,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_DROP -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "drop");
            case ON_CHORUS -> parseStageBlock(
                    dev.relaylyrics.client.studio.animation.AnimationModels.Stage.ACTIVE,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "");
            case ON_KICK -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "kick");
            case ON_SNARE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "snare");
            case ON_VOCAL_PEAK -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "vocal_peak");
            case ON_VOCAL_HOLD -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD, "vocal_hold");
            case ON_SILENCE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, "silence");
            case ON_SECTION_CHANGE -> parseStageBlock(dev.relaylyrics.client.studio.animation.AnimationModels.Stage.MUSIC_EVENT,
                    dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE, "section_change");
            case SEQUENCE -> parseSequenceBlock(false);
            case PARALLEL -> parseSequenceBlock(true);
            case PASS -> {
                advance();
                consumeEndOfLine();
                yield new ScriptAst.PassStmt(tok.line(), tok.column());
            }
            default -> parseAssignmentOrExprStmt();
        };
    }

    private ScriptAst.Stmt parseIf() {
        ScriptToken ifTok = advance();
        List<ScriptAst.Branch> branches = new ArrayList<>();
        ScriptAst.Expr firstCond = parseExpression();
        expect(ScriptToken.Type.COLON, "Esperado ':' após condição de 'if'");
        List<ScriptAst.Stmt> firstBody = parseBlock();
        branches.add(new ScriptAst.Branch(firstCond, firstBody, ifTok.line(), ifTok.column()));

        skipNewlines();
        while (check(ScriptToken.Type.ELIF)) {
            ScriptToken elifTok = advance();
            ScriptAst.Expr cond = parseExpression();
            expect(ScriptToken.Type.COLON, "Esperado ':' após condição de 'elif'");
            List<ScriptAst.Stmt> body = parseBlock();
            branches.add(new ScriptAst.Branch(cond, body, elifTok.line(), elifTok.column()));
            skipNewlines();
        }

        List<ScriptAst.Stmt> elseBody = List.of();
        if (match(ScriptToken.Type.ELSE)) {
            expect(ScriptToken.Type.COLON, "Esperado ':' após 'else'");
            elseBody = parseBlock();
        }
        return new ScriptAst.IfStmt(branches, elseBody, ifTok.line(), ifTok.column());
    }

    private ScriptAst.Stmt parseDef() {
        ScriptToken defTok = advance();
        if (insideFunction || nestingDepth > 0) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, defTok.line(), defTok.column(),
                    "Funções 'def' devem ser declaradas no nível principal");
        }
        if (functions.size() >= MAX_FUNCTIONS) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, defTok.line(), defTok.column(),
                    "Limite de " + MAX_FUNCTIONS + " funções atingido");
        }
        ScriptToken nameTok = expect(ScriptToken.Type.IDENT, "Esperado nome da função após 'def'");
        if (RESERVED_CONTEXTS.contains(nameTok.lexeme())) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, nameTok.line(), nameTok.column(),
                    "Nome reservado não pode ser usado como função: '" + nameTok.lexeme() + "'");
        }
        expect(ScriptToken.Type.LPAREN, "Esperado '(' após nome da função");
        List<String> params = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (!check(ScriptToken.Type.RPAREN)) {
            do {
                ScriptToken param = expect(ScriptToken.Type.IDENT, "Esperado nome de parâmetro");
                if (RESERVED_CONTEXTS.contains(param.lexeme())) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, param.line(), param.column(),
                            "Parâmetro não pode usar nome reservado '" + param.lexeme() + "'");
                }
                if (!seen.add(param.lexeme())) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, param.line(), param.column(),
                            "Parâmetro duplicado: '" + param.lexeme() + "'");
                }
                params.add(param.lexeme());
            } while (match(ScriptToken.Type.COMMA));
        }
        expect(ScriptToken.Type.RPAREN, "Esperado ')' após parâmetros da função");
        expect(ScriptToken.Type.COLON, "Esperado ':' após assinatura da função");

        boolean prevInside = insideFunction;
        insideFunction = true;
        List<ScriptAst.Stmt> body;
        try {
            body = parseBlock();
        } finally {
            insideFunction = prevInside;
        }
        ScriptAst.DefStmt def = new ScriptAst.DefStmt(nameTok.lexeme(), params, body, defTok.line(), defTok.column());
        functions.put(def.name(), def);
        return def;
    }

    private ScriptAst.Stmt parseConst() {
        ScriptToken constTok = advance();
        ScriptToken nameTok = expect(ScriptToken.Type.IDENT, "Esperado nome da constante após 'const'");
        if (RESERVED_CONTEXTS.contains(nameTok.lexeme())) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, nameTok.line(), nameTok.column(),
                    "Não é permitido declarar constante com nome reservado '" + nameTok.lexeme() + "'");
        }
        expect(ScriptToken.Type.ASSIGN, "Esperado '=' na declaração de constante");
        ScriptAst.Expr value = parseExpression();
        consumeEndOfLine();
        return new ScriptAst.AssignStmt(nameTok.lexeme(), value, true, constTok.line(), constTok.column());
    }

    private ScriptAst.Stmt parseParam() {
        ScriptToken paramTok = advance();
        if (insideFunction || nestingDepth > 0) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, paramTok.line(), paramTok.column(),
                    "'param' deve ser declarado no nível principal");
        }
        ScriptToken nameTok = expect(ScriptToken.Type.IDENT, "Esperado nome do parâmetro após 'param'");
        if (RESERVED_CONTEXTS.contains(nameTok.lexeme())) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, nameTok.line(), nameTok.column(),
                    "Nome reservado não pode ser usado como parâmetro: '" + nameTok.lexeme() + "'");
        }
        expect(ScriptToken.Type.ASSIGN, "Esperado '=' na declaração de 'param'");
        double defaultValue = evalConstNumber(parseExpression(), "param");
        double min = 0.0;
        double max = Math.max(10.0, Math.abs(defaultValue) * 2.0);
        if (check(ScriptToken.Type.IDENT) && "range".equals(peek().lexeme())) {
            advance();
            expect(ScriptToken.Type.LPAREN, "Esperado '(' após 'range'");
            min = evalConstNumber(parseExpression(), "range.min");
            expect(ScriptToken.Type.COMMA, "Esperado ',' em range(min, max)");
            max = evalConstNumber(parseExpression(), "range.max");
            expect(ScriptToken.Type.RPAREN, "Esperado ')' após range(min, max)");
        }
        consumeEndOfLine();
        var decl = new ScriptAst.ParamDecl(nameTok.lexeme(), defaultValue, min, max, paramTok.line(), paramTok.column());
        params.add(decl);
        return new ScriptAst.ParamStmt(decl, paramTok.line(), paramTok.column());
    }

    private ScriptAst.Stmt parseLayerBlock() {
        ScriptToken layerTok = advance();
        String layerName = "layer";
        if (match(ScriptToken.Type.LPAREN)) {
            ScriptAst.Expr nameExpr = parseExpression();
            layerName = evalConstString(nameExpr, "layer");
            expect(ScriptToken.Type.RPAREN, "Esperado ')' após nome da camada");
        }
        expect(ScriptToken.Type.COLON, "Esperado ':' após layer(...)");
        List<ScriptAst.Stmt> body = parseBlock();
        return new ScriptAst.LayerBlockStmt(layerName, body, layerTok.line(), layerTok.column());
    }

    private ScriptAst.Stmt parseParticlesBlock() {
        ScriptToken tok = advance();
        String emitterName = "particles";
        if (match(ScriptToken.Type.LPAREN)) {
            ScriptAst.Expr nameExpr = parseExpression();
            emitterName = evalConstString(nameExpr, "particles");
            expect(ScriptToken.Type.RPAREN, "Esperado ')' após nome do emissor");
        }
        expect(ScriptToken.Type.COLON, "Esperado ':' após particles(...)");
        List<ScriptAst.Stmt> body = parseBlock();
        return new ScriptAst.ParticlesBlockStmt(emitterName, body, tok.line(), tok.column());
    }

    private ScriptAst.Stmt parseReturn() {
        ScriptToken retTok = advance();
        if (!insideFunction) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, retTok.line(), retTok.column(),
                    "'return' só pode ser usado dentro de uma função 'def'");
        }
        ScriptAst.Expr value = null;
        if (!check(ScriptToken.Type.NEWLINE) && !check(ScriptToken.Type.DEDENT) && !check(ScriptToken.Type.EOF)) {
            value = parseExpression();
        }
        consumeEndOfLine();
        return new ScriptAst.ReturnStmt(value, retTok.line(), retTok.column());
    }

    private ScriptAst.Stmt parseAssignmentOrExprStmt() {
        ScriptAst.Expr expr = parseExpression();
        if (match(ScriptToken.Type.ASSIGN)) {
            ScriptToken eqTok = previous();
            ScriptAst.Expr value = parseExpression();
            consumeEndOfLine();
            if (expr instanceof ScriptAst.VarExpr varExpr) {
                if (RESERVED_CONTEXTS.contains(varExpr.name())) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, varExpr.line(), varExpr.column(),
                            "Não é permitido sobrescrever o contexto '" + varExpr.name() + "'");
                }
                return new ScriptAst.AssignStmt(varExpr.name(), value, false, varExpr.line(), varExpr.column());
            }
            if (expr instanceof ScriptAst.PropExpr propExpr && propExpr.target() instanceof ScriptAst.VarExpr targetVar) {
                validateGroundAssignment(targetVar.name(), propExpr.property(), value, propExpr.line(), propExpr.column());
                return new ScriptAst.PropAssignStmt(
                        targetVar.name(), propExpr.property(), value, propExpr.line(), propExpr.column());
            }
            if (expr instanceof ScriptAst.PropExpr propExpr
                    && propExpr.target() instanceof ScriptAst.PropExpr innerProp
                    && innerProp.target() instanceof ScriptAst.VarExpr rootVar) {
                validateGroundAssignment(rootVar.name(), innerProp.property() + "." + propExpr.property(), value, propExpr.line(), propExpr.column());
                return new ScriptAst.PropAssignStmt(
                        rootVar.name(), innerProp.property() + "." + propExpr.property(), value, propExpr.line(), propExpr.column());
            }
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, eqTok.line(), eqTok.column(),
                    "Alvo de atribuição inválido");
        }
        consumeEndOfLine();
        return new ScriptAst.ExprStmt(expr, expr.line(), expr.column());
    }

    private static void validateGroundAssignment(String target,String property,ScriptAst.Expr value,int line,int col) {
        if(GroundScriptValidation.readOnly(target,property))
            throw new LyricaScriptException(LyricaScriptException.Kind.SYNTAX,line,col,"Contexto somente leitura: "+target+"."+property);
        if("scene".equals(target) && value instanceof ScriptAst.LiteralExpr literal)
            GroundScriptValidation.validate(property,literal.value(),line,col,LyricaScriptException.Kind.SYNTAX);
    }

    private List<ScriptAst.Stmt> parseBlock() {
        if (++nestingDepth > MAX_NESTING_DEPTH) {
            ScriptToken cur = peek();
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SANDBOX, cur.line(), cur.column(),
                    "Aninhamento excede o limite de " + MAX_NESTING_DEPTH + " níveis");
        }
        try {
            expect(ScriptToken.Type.NEWLINE, "Esperada quebra de linha após ':'");
            skipNewlines();
            expect(ScriptToken.Type.INDENT, "Esperado bloco indentado após ':'");
            List<ScriptAst.Stmt> body = new ArrayList<>();
            while (!check(ScriptToken.Type.DEDENT) && !check(ScriptToken.Type.EOF)) {
                skipNewlines();
                if (check(ScriptToken.Type.DEDENT) || check(ScriptToken.Type.EOF)) break;
                body.add(parseStatement());
                skipNewlines();
            }
            if (body.isEmpty()) {
                ScriptToken cur = peek();
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.SYNTAX, cur.line(), cur.column(),
                        "Bloco indentado vazio; use 'pass' se intencional");
            }
            expect(ScriptToken.Type.DEDENT, "Esperado fim do bloco indentado");
            return body;
        } finally {
            nestingDepth--;
        }
    }

    private ScriptAst.Expr parseExpression() {
        return parseOr();
    }

    private ScriptAst.Expr parseOr() {
        ScriptAst.Expr left = parseAnd();
        while (match(ScriptToken.Type.OR)) {
            ScriptToken op = previous();
            ScriptAst.Expr right = parseAnd();
            left = new ScriptAst.BinaryExpr(left, ScriptAst.BinaryOp.OR, right, op.line(), op.column());
        }
        return left;
    }

    private ScriptAst.Expr parseAnd() {
        ScriptAst.Expr left = parseNot();
        while (match(ScriptToken.Type.AND)) {
            ScriptToken op = previous();
            ScriptAst.Expr right = parseNot();
            left = new ScriptAst.BinaryExpr(left, ScriptAst.BinaryOp.AND, right, op.line(), op.column());
        }
        return left;
    }

    private ScriptAst.Expr parseNot() {
        if (match(ScriptToken.Type.NOT)) {
            ScriptToken op = previous();
            ScriptAst.Expr operand = parseNot();
            return new ScriptAst.UnaryExpr(ScriptAst.UnaryOp.NOT, operand, op.line(), op.column());
        }
        return parseComparison();
    }

    private ScriptAst.Expr parseComparison() {
        ScriptAst.Expr left = parseAdditive();
        while (check(ScriptToken.Type.EQ) || check(ScriptToken.Type.NEQ)
                || check(ScriptToken.Type.LT) || check(ScriptToken.Type.LTE)
                || check(ScriptToken.Type.GT) || check(ScriptToken.Type.GTE)) {
            ScriptToken opTok = advance();
            ScriptAst.BinaryOp op = switch (opTok.type()) {
                case EQ -> ScriptAst.BinaryOp.EQ;
                case NEQ -> ScriptAst.BinaryOp.NEQ;
                case LT -> ScriptAst.BinaryOp.LT;
                case LTE -> ScriptAst.BinaryOp.LTE;
                case GT -> ScriptAst.BinaryOp.GT;
                case GTE -> ScriptAst.BinaryOp.GTE;
                default -> throw new IllegalStateException();
            };
            ScriptAst.Expr right = parseAdditive();
            left = new ScriptAst.BinaryExpr(left, op, right, opTok.line(), opTok.column());
        }
        return left;
    }

    private ScriptAst.Expr parseAdditive() {
        ScriptAst.Expr left = parseMultiplicative();
        while (check(ScriptToken.Type.PLUS) || check(ScriptToken.Type.MINUS)) {
            ScriptToken opTok = advance();
            ScriptAst.BinaryOp op = opTok.type() == ScriptToken.Type.PLUS
                    ? ScriptAst.BinaryOp.ADD : ScriptAst.BinaryOp.SUB;
            ScriptAst.Expr right = parseMultiplicative();
            left = new ScriptAst.BinaryExpr(left, op, right, opTok.line(), opTok.column());
        }
        return left;
    }

    private ScriptAst.Expr parseMultiplicative() {
        ScriptAst.Expr left = parseUnary();
        while (check(ScriptToken.Type.STAR) || check(ScriptToken.Type.SLASH) || check(ScriptToken.Type.PERCENT)) {
            ScriptToken opTok = advance();
            ScriptAst.BinaryOp op = switch (opTok.type()) {
                case STAR -> ScriptAst.BinaryOp.MUL;
                case SLASH -> ScriptAst.BinaryOp.DIV;
                case PERCENT -> ScriptAst.BinaryOp.MOD;
                default -> throw new IllegalStateException();
            };
            ScriptAst.Expr right = parseUnary();
            left = new ScriptAst.BinaryExpr(left, op, right, opTok.line(), opTok.column());
        }
        return left;
    }

    private ScriptAst.Expr parseUnary() {
        if (match(ScriptToken.Type.MINUS)) {
            ScriptToken op = previous();
            return new ScriptAst.UnaryExpr(ScriptAst.UnaryOp.NEG, parseUnary(), op.line(), op.column());
        }
        if (match(ScriptToken.Type.PLUS)) {
            ScriptToken op = previous();
            return new ScriptAst.UnaryExpr(ScriptAst.UnaryOp.POS, parseUnary(), op.line(), op.column());
        }
        return parsePostfix();
    }

    private ScriptAst.Expr parsePostfix() {
        ScriptAst.Expr expr = parsePrimary();
        while (true) {
            if (match(ScriptToken.Type.DOT)) {
                ScriptToken dot = previous();
                ScriptToken prop = expect(ScriptToken.Type.IDENT, "Esperado nome da propriedade após '.'");
                if (expr instanceof ScriptAst.VarExpr v) {
                    String target = v.name();
                    if ("world".equals(target) || "player".equals(target) || "camera".equals(target)) {
                        readsWorldEnvironment = true;
                    }
                }
                if (CLOCK_PROPERTIES.contains(prop.lexeme())) readsDynamicTime = true;
                if (match(ScriptToken.Type.LPAREN)) {
                    List<ScriptAst.Expr> args = new ArrayList<>();
                    Map<String, ScriptAst.Expr> named = new LinkedHashMap<>();
                    parseArgList(args, named);
                    if (expr instanceof ScriptAst.VarExpr target && "world".equals(target.name())
                            && (prop.lexeme().equals("face_player") || prop.lexeme().equals("face_camera"))) readsDynamicTime = true;
                    expr = new ScriptAst.MethodCallExpr(expr, prop.lexeme(), args, named, dot.line(), dot.column());
                } else {
                    expr = new ScriptAst.PropExpr(expr, prop.lexeme(), dot.line(), dot.column());
                }
            } else if (match(ScriptToken.Type.LBRACKET)) {
                ScriptToken open = previous();
                ScriptAst.Expr index = parseExpression();
                expect(ScriptToken.Type.RBRACKET, "Esperado ']' após índice");
                expr = new ScriptAst.IndexExpr(expr, index, open.line(), open.column());
            } else {
                break;
            }
        }
        return expr;
    }

    private ScriptAst.Expr parsePrimary() {
        ScriptToken tok = peek();
        return switch (tok.type()) {
            case NUMBER -> {
                advance();
                try {
                    yield new ScriptAst.LiteralExpr(new ScriptValue.Num(Double.parseDouble(tok.lexeme())), tok.line(), tok.column());
                } catch (NumberFormatException ex) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, tok.line(), tok.column(),
                            "Número inválido: '" + tok.lexeme() + "'");
                }
            }
            case STRING -> {
                advance();
                yield new ScriptAst.LiteralExpr(new ScriptValue.Str(tok.lexeme()), tok.line(), tok.column());
            }
            case TRUE -> {
                advance();
                yield new ScriptAst.LiteralExpr(ScriptValue.Bool.TRUE, tok.line(), tok.column());
            }
            case FALSE -> {
                advance();
                yield new ScriptAst.LiteralExpr(ScriptValue.Bool.FALSE, tok.line(), tok.column());
            }
            case NONE -> {
                advance();
                yield new ScriptAst.LiteralExpr(ScriptValue.NoneVal.NONE, tok.line(), tok.column());
            }
            case IDENT -> {
                advance();
                if (match(ScriptToken.Type.LPAREN)) {
                    List<ScriptAst.Expr> args = new ArrayList<>();
                    Map<String, ScriptAst.Expr> named = new LinkedHashMap<>();
                    parseArgList(args, named);
                    if (WORLD_FUNCTIONS.contains(tok.lexeme())) {
                        readsWorldEnvironment = true;
                    }
                    if (CLOCK_CALLS.contains(tok.lexeme()) || tok.lexeme().equals("face_player") || tok.lexeme().equals("face_camera"))
                        readsDynamicTime = true;
                    yield new ScriptAst.CallExpr(tok.lexeme(), args, named, tok.line(), tok.column());
                }
                if (CLOCK_VARIABLES.contains(tok.lexeme())) readsDynamicTime = true;
                if ("world".equals(tok.lexeme()) || "player".equals(tok.lexeme()) || "camera".equals(tok.lexeme())) {
                    readsWorldEnvironment = true;
                }
                yield new ScriptAst.VarExpr(tok.lexeme(), tok.line(), tok.column());
            }
            case LPAREN -> {
                advance();
                ScriptAst.Expr inner = parseExpression();
                expect(ScriptToken.Type.RPAREN, "Esperado ')'");
                yield inner;
            }
            case LBRACKET -> {
                advance();
                List<ScriptAst.Expr> elements = new ArrayList<>();
                if (!check(ScriptToken.Type.RBRACKET)) {
                    do {
                        if (check(ScriptToken.Type.RBRACKET)) break;
                        elements.add(parseExpression());
                    } while (match(ScriptToken.Type.COMMA));
                }
                expect(ScriptToken.Type.RBRACKET, "Esperado ']'");
                yield new ScriptAst.ListExpr(elements, tok.line(), tok.column());
            }
            default -> throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, tok.line(), tok.column(),
                    "Expressão esperada, encontrado '" + (tok.lexeme().isEmpty() ? tok.type().name() : tok.lexeme()) + "'");
        };
    }

    private void parseArgList(List<ScriptAst.Expr> positional, Map<String, ScriptAst.Expr> named) {
        if (!check(ScriptToken.Type.RPAREN)) {
            do {
                if (check(ScriptToken.Type.RPAREN)) break;
                if (check(ScriptToken.Type.IDENT) && peekNext().type() == ScriptToken.Type.ASSIGN) {
                    ScriptToken argName = advance();
                    advance(); // '='
                    named.put(argName.lexeme(), parseExpression());
                } else {
                    if (!named.isEmpty()) {
                        ScriptToken cur = peek();
                        throw new LyricaScriptException(
                                LyricaScriptException.Kind.SYNTAX, cur.line(), cur.column(),
                                "Argumento posicional não pode aparecer após argumento nomeado");
                    }
                    positional.add(parseExpression());
                }
            } while (match(ScriptToken.Type.COMMA));
        }
        expect(ScriptToken.Type.RPAREN, "Esperado ')' após argumentos");
    }

    private ScriptToken peekNext() {
        return pos + 1 < tokens.size() ? tokens.get(pos + 1) : tokens.getLast();
    }

    private void skipNewlines() {
        while (match(ScriptToken.Type.NEWLINE)) { }
    }

    private void consumeEndOfLine() {
        if (check(ScriptToken.Type.NEWLINE)) {
            advance();
            return;
        }
        if (check(ScriptToken.Type.DEDENT) || check(ScriptToken.Type.EOF)) {
            return;
        }
        ScriptToken tok = peek();
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, tok.line(), tok.column(),
                "Esperada quebra de linha após instrução, encontrado '" + tok.lexeme() + "'");
    }

    private boolean check(ScriptToken.Type type) {
        return peek().type() == type;
    }

    private boolean match(ScriptToken.Type type) {
        if (!check(type)) return false;
        advance();
        return true;
    }

    private ScriptToken expect(ScriptToken.Type type, String message) {
        if (check(type)) return advance();
        ScriptToken tok = peek();
        throw new LyricaScriptException(LyricaScriptException.Kind.SYNTAX, tok.line(), tok.column(), message);
    }

    private ScriptToken peek() {
        return pos < tokens.size() ? tokens.get(pos) : tokens.getLast();
    }

    private ScriptToken previous() {
        return tokens.get(Math.max(0, pos - 1));
    }

    private ScriptToken advance() {
        ScriptToken tok = peek();
        if (pos < tokens.size() - 1) pos++;
        return tok;
    }

    private ScriptAst.Stmt parseFor() {
        ScriptToken forTok = advance();
        ScriptToken varTok = expect(ScriptToken.Type.IDENT, "Esperado nome da variável após 'for'");
        if (RESERVED_CONTEXTS.contains(varTok.lexeme())) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, varTok.line(), varTok.column(),
                    "Variável de loop não pode usar nome reservado '" + varTok.lexeme() + "'");
        }
        expect(ScriptToken.Type.IN, "Esperado 'in' após variável do loop 'for'");
        ScriptAst.Expr iterable = parseExpression();
        expect(ScriptToken.Type.COLON, "Esperado ':' após expressão do loop 'for'");
        List<ScriptAst.Stmt> body = parseBlock();
        return new ScriptAst.ForStmt(varTok.lexeme(), iterable, body, forTok.line(), forTok.column());
    }

    private ScriptAst.Stmt parseStageBlock(
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope forcedScope,
            String musicEvent) {
        ScriptToken tok = advance();
        if (insideFunction || nestingDepth > 0) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, tok.line(), tok.column(),
                    "Blocos de estágio/evento devem ficar no nível principal");
        }
        var scope = forcedScope != null ? forcedScope : dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD;
        if (match(ScriptToken.Type.LPAREN)) {
            if (!check(ScriptToken.Type.RPAREN)) {
                ScriptToken scopeTok = expect(ScriptToken.Type.IDENT, "Esperado escopo ('phrase', 'word' ou 'char')");
                scope = switch (scopeTok.lexeme().toLowerCase(java.util.Locale.ROOT)) {
                    case "phrase", "line", "frase" -> dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE;
                    case "group", "grupo" -> dev.relaylyrics.client.studio.animation.AnimationModels.Scope.GROUP;
                    case "word", "palavra" -> dev.relaylyrics.client.studio.animation.AnimationModels.Scope.WORD;
                    case "char", "character", "letter", "letra", "caractere" -> dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR;
                    default -> throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, scopeTok.line(), scopeTok.column(),
                            "Escopo inválido: '" + scopeTok.lexeme() + "' (use 'phrase', 'group', 'word' ou 'char')");
                };
            }
            expect(ScriptToken.Type.RPAREN, "Esperado ')' após escopo");
        }
        expect(ScriptToken.Type.COLON, "Esperado ':' após estágio de animação");
        List<ScriptAst.Stmt> body = parseBlock();
        return new ScriptAst.StageBlockStmt(stage, scope, body, musicEvent, tok.line(), tok.column());
    }

    private ScriptAst.Stmt parseSequenceBlock(boolean parallel) {
        ScriptToken tok = advance();
        expect(ScriptToken.Type.COLON, "Esperado ':' após '" + (parallel ? "parallel" : "sequence") + "'");
        List<ScriptAst.Stmt> body = parseBlock();
        return new ScriptAst.SequenceBlockStmt(parallel, body, tok.line(), tok.column());
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram compileAnimationProgram(
            List<ScriptAst.Stmt> statements) {
        List<dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack> tracks = new ArrayList<>();
        List<dev.relaylyrics.client.studio.animation.AnimationModels.SpringTrack> springTracks = new ArrayList<>();
        dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec[] transitionSpec = {
                dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec.DEFAULT
        };
        double[] overlapSec = { 0.0 };
        for (ScriptAst.Stmt stmt : statements) {
            if (stmt instanceof ScriptAst.StageBlockStmt stage) {
                collectAnimationStatements(stage.body(), stage.stage(), stage.scope(), stage.musicEvent(),
                        false, 0.0, null, tracks, springTracks, overlapSec, transitionSpec);
            } else if (stmt instanceof ScriptAst.ExprStmt exprStmt
                    && exprStmt.expr() instanceof ScriptAst.CallExpr call
                    && "transition".equals(call.name())) {
                var parsed = parseTransitionSpec(call);
                transitionSpec[0] = parsed;
                overlapSec[0] = parsed.durationSec();
            }
        }
        if (tracks.isEmpty() && springTracks.isEmpty() && overlapSec[0] <= 0.0
                && !transitionSpec[0].preserveMatchingWords()) {
            return dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram.EMPTY;
        }
        boolean hasChar = false;
        boolean hasExit = false;
        for (var tr : tracks) {
            if (tr.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR) hasChar = true;
            if (tr.stage() == dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT) hasExit = true;
        }
        for (var sp : springTracks) {
            if (sp.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR) hasChar = true;
            if (sp.stage() == dev.relaylyrics.client.studio.animation.AnimationModels.Stage.EXIT) hasExit = true;
        }
        return new dev.relaylyrics.client.studio.animation.AnimationModels.AnimationProgram(
                tracks, overlapSec[0], hasChar, hasExit, springTracks, transitionSpec[0]);
    }

    private static double collectAnimationStatements(
            List<ScriptAst.Stmt> body,
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope defaultScope,
            String musicEvent,
            boolean sequential,
            double seqCursor,
            ScriptAst.Expr conditionExpr,
            List<dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack> out,
            List<dev.relaylyrics.client.studio.animation.AnimationModels.SpringTrack> springOut,
            double[] overlapSec,
            dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec[] transitionSpec) {
        double cursor = seqCursor;
        for (ScriptAst.Stmt stmt : body) {
            if (stmt instanceof ScriptAst.PassStmt) continue;
            if (stmt instanceof ScriptAst.AssignStmt) continue;
            if (stmt instanceof ScriptAst.IfStmt ifStmt) {
                ScriptAst.Expr negPrev = null;
                for (ScriptAst.Branch b : ifStmt.branches()) {
                    ScriptAst.Expr cond = negPrev == null ? b.condition()
                            : new ScriptAst.BinaryExpr(negPrev, ScriptAst.BinaryOp.AND, b.condition(), b.line(), b.column());
                    ScriptAst.Expr combined = conditionExpr == null ? cond
                            : new ScriptAst.BinaryExpr(conditionExpr, ScriptAst.BinaryOp.AND, cond, b.line(), b.column());
                    double endC = collectAnimationStatements(b.body(), stage, defaultScope, musicEvent,
                            sequential, cursor, combined, out, springOut, overlapSec, transitionSpec);
                    if (sequential) cursor = Math.max(cursor, endC);
                    ScriptAst.Expr notB = new ScriptAst.UnaryExpr(ScriptAst.UnaryOp.NOT, b.condition(), b.line(), b.column());
                    negPrev = negPrev == null ? notB : new ScriptAst.BinaryExpr(negPrev, ScriptAst.BinaryOp.AND, notB, b.line(), b.column());
                }
                if (!ifStmt.elseBody().isEmpty() && negPrev != null) {
                    ScriptAst.Expr combined = conditionExpr == null ? negPrev
                            : new ScriptAst.BinaryExpr(conditionExpr, ScriptAst.BinaryOp.AND, negPrev, ifStmt.line(), ifStmt.column());
                    double endC = collectAnimationStatements(ifStmt.elseBody(), stage, defaultScope, musicEvent,
                            sequential, cursor, combined, out, springOut, overlapSec, transitionSpec);
                    if (sequential) cursor = Math.max(cursor, endC);
                }
                continue;
            }
            if (stmt instanceof ScriptAst.SequenceBlockStmt seqBlock) {
                double endCursor = collectAnimationStatements(
                        seqBlock.body(), stage, defaultScope, musicEvent, !seqBlock.parallel(),
                        sequential ? cursor : 0.0, conditionExpr, out, springOut, overlapSec, transitionSpec);
                if (sequential) cursor = endCursor;
                continue;
            }
            if (stmt instanceof ScriptAst.ExprStmt exprStmt && exprStmt.expr() instanceof ScriptAst.CallExpr call) {
                if ("transition".equals(call.name())) {
                    var parsed = parseTransitionSpec(call);
                    transitionSpec[0] = parsed;
                    overlapSec[0] = parsed.durationSec();
                    continue;
                }
                if ("animate".equals(call.name())) {
                    var track = compileAnimateCall(call, stage, defaultScope, sequential ? cursor : 0.0, conditionExpr, musicEvent);
                    out.add(track);
                    if (sequential) cursor += Math.max(0.0, track.delaySec()) + track.totalKeyframeSpanSec();
                    continue;
                }
                if ("keyframes".equals(call.name())) {
                    var track = compileKeyframesCall(call, stage, defaultScope, sequential ? cursor : 0.0, conditionExpr, musicEvent);
                    out.add(track);
                    if (sequential) cursor += Math.max(0.0, track.delaySec()) + track.totalKeyframeSpanSec();
                    continue;
                }
                if ("spring_to".equals(call.name())) {
                    springOut.add(compileSpringToCall(call, stage, defaultScope, musicEvent));
                    continue;
                }
                if ("emit".equals(call.name())) {
                    continue;
                }
            }
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, stmt.line(), stmt.column(),
                    "Dentro de blocos de animação use 'animate(...)', 'keyframes(...)', 'spring_to(...)', 'if/else', 'sequence:', 'parallel:' ou 'transition(...)'");
        }
        return cursor;
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec parseTransitionSpec(ScriptAst.CallExpr call) {
        String style = call.namedArgs().containsKey("style")
                ? evalConstString(call.namedArgs().get("style"), "style")
                : "crossfade";
        ScriptAst.Expr durExpr = call.namedArgs().containsKey("overlap")
                ? call.namedArgs().get("overlap")
                : (call.namedArgs().containsKey("duration")
                        ? call.namedArgs().get("duration")
                        : (!call.args().isEmpty() ? call.args().get(0) : null));
        double duration = durExpr == null ? 0.35 : Math.clamp(evalConstNumber(durExpr, "duration"), 0.0, 3.0);
        boolean preserveMatching = call.namedArgs().containsKey("preserve_matching_words")
                && evalConstBool(call.namedArgs().get("preserve_matching_words"), "preserve_matching_words");
        return new dev.relaylyrics.client.studio.animation.AnimationModels.TransitionSpec(
                style, duration, preserveMatching);
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.SpringTrack compileSpringToCall(
            ScriptAst.CallExpr call,
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope defaultScope,
            String musicEvent) {
        if (call.args().size() < 2) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "spring_to() requer 2 argumentos posicionais: (propriedade, alvo)");
        }
        var prop = parseAnimPropertyExpr(call.args().get(0));
        double target = evalConstNumber(call.args().get(1), "target");
        double stiffness = call.namedArgs().containsKey("stiffness")
                ? evalConstNumber(call.namedArgs().get("stiffness"), "stiffness")
                : 180.0;
        double damping = call.namedArgs().containsKey("damping")
                ? evalConstNumber(call.namedArgs().get("damping"), "damping")
                : 22.0;
        double mass = call.namedArgs().containsKey("mass")
                ? evalConstNumber(call.namedArgs().get("mass"), "mass")
                : 1.0;
        double velocity = call.namedArgs().containsKey("velocity")
                ? evalConstNumber(call.namedArgs().get("velocity"), "velocity")
                : 0.0;
        double delay = call.namedArgs().containsKey("delay")
                ? evalConstNumber(call.namedArgs().get("delay"), "delay")
                : 0.0;
        double stagger = call.namedArgs().containsKey("stagger")
                ? evalConstNumber(call.namedArgs().get("stagger"), "stagger")
                : 0.0;
        var scope = call.namedArgs().containsKey("target")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.Scope.parse(
                        evalConstString(call.namedArgs().get("target"), "target"), defaultScope)
                : defaultScope;
        var blend = call.namedArgs().containsKey("blend")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.parse(
                        evalConstString(call.namedArgs().get("blend"), "blend"),
                        dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE)
                : dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE;
        return new dev.relaylyrics.client.studio.animation.AnimationModels.SpringTrack(
                stage, scope, prop, target, stiffness, damping, mass, velocity, delay, stagger, blend, musicEvent);
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.StaggerOrder staggerOrder(ScriptAst.CallExpr call) {
        var value = call.namedArgs().get("stagger_order");
        if (value == null) return dev.relaylyrics.client.studio.animation.AnimationModels.StaggerOrder.FORWARD;
        try {
            return dev.relaylyrics.client.studio.animation.AnimationModels.StaggerOrder.valueOf(
                    evalConstString(value, "stagger_order").toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException invalid) {
            throw new LyricaScriptException(LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "stagger_order aceita forward, reverse, center_out ou edges_in");
        }
    }

    private static boolean elementRelative(ScriptAst.CallExpr call) {
        var value = call.namedArgs().get("time_base");
        if (value == null) return false;
        return switch (evalConstString(value, "time_base")) {
            case "seconds" -> false;
            case "element" -> true;
            default -> throw new LyricaScriptException(LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "time_base aceita seconds ou element");
        };
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack compileAnimateCall(
            ScriptAst.CallExpr call,
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope defaultScope,
            double seqOffsetSec,
            ScriptAst.Expr conditionExpr,
            String musicEvent) {
        if (call.args().size() < 3) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "animate() requer 3 argumentos posicionais: (propriedade, de, ate)");
        }
        var prop = parseAnimPropertyExpr(call.args().get(0));
        double duration = call.namedArgs().containsKey("duration")
                ? Math.max(0.01, evalConstNumber(call.namedArgs().get("duration"), "duration"))
                : 0.4;
        ScriptAst.Expr delayExpr = call.namedArgs().get("delay");
        Double delayConst = tryFoldNumber(delayExpr);
        double delay = delayConst != null ? Math.clamp(delayConst, -2.0, 5.0) : 0.0;
        ScriptAst.Expr staggerExpr = call.namedArgs().get("stagger");
        Double staggerConst = tryFoldNumber(staggerExpr);
        double stagger = staggerConst != null ? Math.max(0.0, staggerConst) : 0.0;
        double anticipation = call.namedArgs().containsKey("anticipation")
                ? Math.clamp(evalConstNumber(call.namedArgs().get("anticipation"), "anticipation"), 0.0, 2.0)
                : 0.0;
        double overshoot = call.namedArgs().containsKey("overshoot")
                ? evalConstNumber(call.namedArgs().get("overshoot"), "overshoot")
                : 1.70158;
        boolean relative = call.namedArgs().containsKey("relative")
                && evalConstBool(call.namedArgs().get("relative"), "relative");
        boolean yoyo = call.namedArgs().containsKey("yoyo")
                && evalConstBool(call.namedArgs().get("yoyo"), "yoyo");
        boolean musicRelative = call.namedArgs().containsKey("music_relative")
                && evalConstBool(call.namedArgs().get("music_relative"), "music_relative");
        int repeat = call.namedArgs().containsKey("repeat")
                ? (int) Math.round(evalConstNumber(call.namedArgs().get("repeat"), "repeat"))
                : 0;
        var scope = call.namedArgs().containsKey("target")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.Scope.parse(
                        evalConstString(call.namedArgs().get("target"), "target"), defaultScope)
                : defaultScope;
        String selector = call.namedArgs().containsKey("selector")
                ? evalConstString(call.namedArgs().get("selector"), "selector")
                : "";
        var blendMode = call.namedArgs().containsKey("blend")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.parse(
                        evalConstString(call.namedArgs().get("blend"), "blend"),
                        relative ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.ADDITIVE
                                : dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE)
                : (relative ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.ADDITIVE
                        : dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE);
        var easing = call.namedArgs().containsKey("easing")
                ? parseEasingExpr(call.namedArgs().get("easing"), overshoot)
                : dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.EASE_OUT_CUBIC;

        List<dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe> kfs;
        if (prop == dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.COLOR) {
            int c1 = evalConstColor(call.args().get(1));
            int c2 = evalConstColor(call.args().get(2));
            kfs = List.of(
                    new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                            0.0, 0.0, c1, dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.LINEAR),
                    new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                            duration, 0.0, c2, easing));
        } else {
            ScriptAst.Expr fromExpr = call.args().get(1);
            ScriptAst.Expr toExpr = call.args().get(2);
            Double fromConst = tryFoldNumber(fromExpr);
            Double toConst = tryFoldNumber(toExpr);
            kfs = List.of(
                    new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                            0.0, fromConst != null ? fromConst : 0.0, null,
                            dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.LINEAR,
                            null, fromConst != null ? null : fromExpr),
                    new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                            duration, toConst != null ? toConst : 0.0, null, easing,
                            null, toConst != null ? null : toExpr));
        }
        return new dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack(
                stage, scope, prop, kfs, delay, stagger, seqOffsetSec, relative, repeat, yoyo, musicRelative,
                delayConst != null ? null : delayExpr, staggerConst != null ? null : staggerExpr,
                conditionExpr, selector, blendMode, anticipation, musicEvent, staggerOrder(call), elementRelative(call));
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack compileKeyframesCall(
            ScriptAst.CallExpr call,
            dev.relaylyrics.client.studio.animation.AnimationModels.Stage stage,
            dev.relaylyrics.client.studio.animation.AnimationModels.Scope defaultScope,
            double seqOffsetSec,
            ScriptAst.Expr conditionExpr,
            String musicEvent) {
        if (call.args().size() < 2 || !(call.args().get(1) instanceof ScriptAst.ListExpr kfList)) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "keyframes() requer (propriedade, [[tempo, valor], ...])");
        }
        var prop = parseAnimPropertyExpr(call.args().get(0));
        ScriptAst.Expr delayExpr = call.namedArgs().get("delay");
        Double delayConst = tryFoldNumber(delayExpr);
        double delay = delayConst != null ? Math.clamp(delayConst, -2.0, 5.0) : 0.0;
        ScriptAst.Expr staggerExpr = call.namedArgs().get("stagger");
        Double staggerConst = tryFoldNumber(staggerExpr);
        double stagger = staggerConst != null ? Math.max(0.0, staggerConst) : 0.0;
        double anticipation = call.namedArgs().containsKey("anticipation")
                ? Math.clamp(evalConstNumber(call.namedArgs().get("anticipation"), "anticipation"), 0.0, 2.0)
                : 0.0;
        double overshoot = call.namedArgs().containsKey("overshoot")
                ? evalConstNumber(call.namedArgs().get("overshoot"), "overshoot")
                : 1.70158;
        boolean relative = call.namedArgs().containsKey("relative")
                && evalConstBool(call.namedArgs().get("relative"), "relative");
        boolean yoyo = call.namedArgs().containsKey("yoyo")
                && evalConstBool(call.namedArgs().get("yoyo"), "yoyo");
        boolean musicRelative = call.namedArgs().containsKey("music_relative")
                && evalConstBool(call.namedArgs().get("music_relative"), "music_relative");
        int repeat = call.namedArgs().containsKey("repeat")
                ? (int) Math.round(evalConstNumber(call.namedArgs().get("repeat"), "repeat"))
                : 0;
        var scope = call.namedArgs().containsKey("target")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.Scope.parse(
                        evalConstString(call.namedArgs().get("target"), "target"), defaultScope)
                : defaultScope;
        String selector = call.namedArgs().containsKey("selector")
                ? evalConstString(call.namedArgs().get("selector"), "selector")
                : "";
        var blendMode = call.namedArgs().containsKey("blend")
                ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.parse(
                        evalConstString(call.namedArgs().get("blend"), "blend"),
                        relative ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.ADDITIVE
                                : dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE)
                : (relative ? dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.ADDITIVE
                        : dev.relaylyrics.client.studio.animation.AnimationModels.BlendMode.REPLACE);
        var defaultEasing = call.namedArgs().containsKey("easing")
                ? parseEasingExpr(call.namedArgs().get("easing"), overshoot)
                : dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.EASE_OUT_CUBIC;

        List<dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe> kfs = new ArrayList<>();
        for (ScriptAst.Expr item : kfList.elements()) {
            if (!(item instanceof ScriptAst.ListExpr pair) || pair.elements().size() < 2) {
                throw new LyricaScriptException(
                        LyricaScriptException.Kind.SYNTAX, item.line(), item.column(),
                        "Cada keyframe deve ser [tempo, valor] ou [tempo, valor, easing]");
            }
            ScriptAst.Expr tExpr = pair.elements().get(0);
            Double tConst = tryFoldNumber(tExpr);
            double t = tConst != null ? Math.max(0.0, tConst) : 0.0;
            var easing = pair.elements().size() >= 3
                    ? parseEasingExpr(pair.elements().get(2), overshoot)
                    : defaultEasing;
            if (prop == dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.COLOR) {
                int c = evalConstColor(pair.elements().get(1));
                kfs.add(new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                        t, 0.0, c, easing, tConst != null ? null : tExpr, null));
            } else {
                ScriptAst.Expr vExpr = pair.elements().get(1);
                Double vConst = tryFoldNumber(vExpr);
                kfs.add(new dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe(
                        t, vConst != null ? vConst : 0.0, null, easing,
                        tConst != null ? null : tExpr, vConst != null ? null : vExpr));
            }
        }
        kfs.sort(java.util.Comparator.comparingDouble(dev.relaylyrics.client.studio.animation.AnimationModels.Keyframe::timeSec));
        if (kfs.isEmpty()) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                    "keyframes() precisa de ao menos 1 keyframe");
        }
        return new dev.relaylyrics.client.studio.animation.AnimationModels.AnimationTrack(
                stage, scope, prop, kfs, delay, stagger, seqOffsetSec, relative, repeat, yoyo, musicRelative,
                delayConst != null ? null : delayExpr, staggerConst != null ? null : staggerExpr,
                conditionExpr, selector, blendMode, anticipation, musicEvent, staggerOrder(call), elementRelative(call));
    }

    private static dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty parseAnimPropertyExpr(ScriptAst.Expr expr) {
        String name;
        if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Str s) {
            name = s.value();
        } else if (expr instanceof ScriptAst.VarExpr v) {
            name = v.name();
        } else if (expr instanceof ScriptAst.PropExpr p && p.target() instanceof ScriptAst.VarExpr tv) {
            name = tv.name() + "." + p.property();
        } else {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                    "Propriedade animável esperada (ex: scale, opacity, position.y, rotation.z)");
        }
        var prop = dev.relaylyrics.client.studio.animation.AnimationModels.AnimProperty.parse(name);
        if (prop == null) {
            throw new LyricaScriptException(
                    LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                    "Propriedade animável desconhecida: '" + name + "'");
        }
        return prop;
    }

    private static dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec parseEasingExpr(
            ScriptAst.Expr expr, double overshoot) {
        if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Str s) {
            return dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.named(s.value(), overshoot);
        }
        if (expr instanceof ScriptAst.CallExpr call) {
            if ("bezier".equals(call.name()) || "cubic_bezier".equals(call.name())) {
                if (call.args().size() < 4) {
                    throw new LyricaScriptException(
                            LyricaScriptException.Kind.SYNTAX, call.line(), call.column(),
                            "bezier(x1, y1, x2, y2) requer 4 números");
                }
                return dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.cubicBezier(
                        evalConstNumber(call.args().get(0), "x1"),
                        evalConstNumber(call.args().get(1), "y1"),
                        evalConstNumber(call.args().get(2), "x2"),
                        evalConstNumber(call.args().get(3), "y2"));
            }
            if ("curve".equals(call.name()) && !call.args().isEmpty() && call.args().get(0) instanceof ScriptAst.ListExpr ptsList) {
                List<double[]> pts = new ArrayList<>();
                for (ScriptAst.Expr ptExpr : ptsList.elements()) {
                    if (ptExpr instanceof ScriptAst.ListExpr pair && pair.elements().size() >= 2) {
                        pts.add(new double[]{
                                evalConstNumber(pair.elements().get(0), "t"),
                                evalConstNumber(pair.elements().get(1), "v")
                        });
                    }
                }
                return dev.relaylyrics.client.studio.animation.EasingCurves.EasingSpec.customPoints(pts);
            }
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                "Curva/easing inválida (use string como \"easeOutBack\", bezier(x1,y1,x2,y2) ou curve([...]))");
    }

    private static Double tryFoldNumber(ScriptAst.Expr expr) {
        if (expr == null) return null;
        if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Num n) {
            return n.value();
        }
        if (expr instanceof ScriptAst.UnaryExpr u) {
            Double v = tryFoldNumber(u.operand());
            if (v == null) return null;
            return u.op() == ScriptAst.UnaryOp.NEG ? -v : (u.op() == ScriptAst.UnaryOp.POS ? v : null);
        }
        if (expr instanceof ScriptAst.BinaryExpr b) {
            Double l = tryFoldNumber(b.left());
            Double r = tryFoldNumber(b.right());
            if (l == null || r == null) return null;
            return switch (b.op()) {
                case ADD -> l + r;
                case SUB -> l - r;
                case MUL -> l * r;
                case DIV -> Math.abs(r) < 1e-9 ? 0.0 : l / r;
                case MOD -> Math.abs(r) < 1e-9 ? 0.0 : l % r;
                default -> null;
            };
        }
        return null;
    }

    private static double evalConstNumber(ScriptAst.Expr expr, String label) {
        Double folded = tryFoldNumber(expr);
        if (folded != null) return folded;
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                "Esperado número constante para '" + label + "'");
    }

    private static boolean evalConstBool(ScriptAst.Expr expr, String label) {
        if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) {
            return b.value();
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                "Esperado booleano constante (true/false) para '" + label + "'");
    }

    private static String evalConstString(ScriptAst.Expr expr, String label) {
        if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Str s) {
            return s.value();
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                "Esperado texto constante para '" + label + "'");
    }

    private static int evalConstColor(ScriptAst.Expr expr) {
        if (expr instanceof ScriptAst.LiteralExpr lit) {
            return ScriptValue.parseColor(lit.value(), expr.line(), expr.column());
        }
        throw new LyricaScriptException(
                LyricaScriptException.Kind.SYNTAX, expr.line(), expr.column(),
                "Cor inválida (use hex \"#FF55AA\" ou nome como \"lavender\")");
    }

    private static List<dev.relaylyrics.client.studio.particles.ParticleSpec> compileParticleSpecs(List<ScriptAst.Stmt> statements) {
        var specs = new ArrayList<dev.relaylyrics.client.studio.particles.ParticleSpec>();
        for (ScriptAst.Stmt stmt : statements) {
            if (stmt instanceof ScriptAst.ParticlesBlockStmt pb) {
                specs.add(buildParticleSpecFromBlock(pb.name(), pb.body()));
            } else if (stmt instanceof ScriptAst.StageBlockStmt stage) {
                var defaultTrigger = stageTriggerFor(stage);
                var defaultScope = stage.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR
                        ? dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.CHAR
                        : stage.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.PHRASE
                        ? dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.PHRASE
                        : dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.WORD;
                for (ScriptAst.Stmt inner : stage.body()) {
                    if (inner instanceof ScriptAst.ExprStmt es && es.expr() instanceof ScriptAst.CallExpr call
                            && "emit".equals(call.name())) {
                        specs.add(buildParticleSpecFromEmit(call, defaultTrigger, defaultScope));
                    }
                }
            }
        }
        return specs.isEmpty() ? List.of() : List.copyOf(specs);
    }

    private static dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger stageTriggerFor(ScriptAst.StageBlockStmt stage) {
        if ("ground_impact".equals(stage.musicEvent())) return dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_GROUND_IMPACT;
        if ("kick".equals(stage.musicEvent())) return dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_KICK;
        if ("snare".equals(stage.musicEvent())) return dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_SNARE;
        if ("vocal_peak".equals(stage.musicEvent())) return dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_VOCAL_PEAK;
        if ("drop".equals(stage.musicEvent())) return dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_DROP;
        return switch (stage.stage()) {
            case EXIT -> stage.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR
                    ? dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_CHAR_EXIT
                    : dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_EXIT;
            case IDLE, ACTIVE -> dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_IDLE;
            case BEAT -> dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_BEAT;
            default -> stage.scope() == dev.relaylyrics.client.studio.animation.AnimationModels.Scope.CHAR
                    ? dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_CHAR_ENTER
                    : dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_ENTER;
        };
    }

    private static dev.relaylyrics.client.studio.particles.ParticleSpec buildParticleSpecFromBlock(
            String name, List<ScriptAst.Stmt> body) {
        var acc = new ParticleBuilder(name);
        for (ScriptAst.Stmt s : body) {
            if (s instanceof ScriptAst.AssignStmt a) {
                acc.apply(a.name(), a.value());
            } else if (s instanceof ScriptAst.PropAssignStmt p) {
                acc.apply(p.target() + "." + p.property(), p.value());
            }
        }
        return acc.build();
    }

    private static dev.relaylyrics.client.studio.particles.ParticleSpec buildParticleSpecFromEmit(
            ScriptAst.CallExpr call,
            dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger defaultTrigger,
            dev.relaylyrics.client.studio.particles.ParticleSpec.Scope defaultScope) {
        var acc = new ParticleBuilder("emit_" + call.line());
        acc.trigger = defaultTrigger;
        acc.scope = defaultScope;
        if (!call.args().isEmpty() && call.args().get(0) instanceof ScriptAst.LiteralExpr lit
                && lit.value() instanceof ScriptValue.Str s) {
            acc.particle = s.value();
        }
        for (var entry : call.namedArgs().entrySet()) {
            acc.apply(entry.getKey(), entry.getValue());
        }
        return acc.build();
    }

    private static final class ParticleBuilder {
        final String name;
        String particle = "end_rod";
        dev.relaylyrics.client.studio.particles.ParticleSpec.Scope scope = dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.WORD;
        String matchPattern = "";
        dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger trigger = dev.relaylyrics.client.studio.particles.ParticleSpec.Trigger.ON_ENTER;
        dev.relaylyrics.client.studio.particles.ParticleSpec.Mode mode = dev.relaylyrics.client.studio.particles.ParticleSpec.Mode.BURST;
        dev.relaylyrics.client.studio.particles.ParticleSpec.Origin origin = dev.relaylyrics.client.studio.particles.ParticleSpec.Origin.CENTER;
        int count = 10;
        double rate = 12.0;
        Integer colorRgb = null;
        boolean inheritColor = true;
        double sizeStart = 0.16, sizeEnd = 0.03;
        double lifeMin = 0.45, lifeMax = 0.95;
        double speedMin = 0.4, speedMax = 1.4;
        double dirX = 0.0, dirY = 1.0, dirZ = 0.0;
        double spread = 0.45, gravity = -0.35;
        double rotStart = 0.0, rotEnd = 0.0;
        double fadeIn = 0.08, fadeOut = 0.30;
        String band = "bass";
        double threshold = 0.65;
        long seed = 1337L;
        int targetWordIndex = -1;
        double amplitude = 0.0;
        double frequency = 3.5;
        double drag = 0.0;
        boolean scaleWithWord = true;
        boolean alwaysVisible = true;
        Boolean seeThrough = null;
        boolean fullbright = true;
        boolean beatOnly = false;
        int beatDivisor = 1;

        ParticleBuilder(String name) { this.name = name; }

        void apply(String key, ScriptAst.Expr expr) {
            if (key == null || expr == null) return;
            switch (key) {
                case "particle", "type" -> {
                    if (expr instanceof ScriptAst.CallExpr c && "sprite".equals(c.name()) && !c.args().isEmpty()
                            && c.args().get(0) instanceof ScriptAst.LiteralExpr lit) {
                        particle = "sprite:" + lit.value().asString();
                    } else if (expr instanceof ScriptAst.LiteralExpr lit) {
                        particle = lit.value().asString();
                    }
                }
                case "scope" -> {
                    if (expr instanceof ScriptAst.CallExpr c && "match".equals(c.name()) && !c.args().isEmpty()
                            && c.args().get(0) instanceof ScriptAst.LiteralExpr lit) {
                        scope = dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.MATCH;
                        matchPattern = lit.value().asString();
                    } else if (expr instanceof ScriptAst.CallExpr c && ("word".equals(c.name()) || "index".equals(c.name())) && !c.args().isEmpty()) {
                        scope = dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.INDEX;
                        Double idx = tryFoldNumber(c.args().get(0));
                        if (idx != null) targetWordIndex = Math.max(0, (int) Math.round(idx));
                    } else if (expr instanceof ScriptAst.LiteralExpr lit) {
                        scope = dev.relaylyrics.client.studio.particles.ParticleSpec.parseScope(lit.value().asString());
                    }
                }
                case "word_index" -> {
                    Double n = tryFoldNumber(expr);
                    if (n != null) targetWordIndex = Math.max(0, (int) Math.round(n));
                }
                case "match" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit) {
                        scope = dev.relaylyrics.client.studio.particles.ParticleSpec.Scope.MATCH;
                        matchPattern = lit.value().asString();
                    }
                }
                case "trigger" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit)
                        trigger = dev.relaylyrics.client.studio.particles.ParticleSpec.parseTrigger(lit.value().asString());
                }
                case "mode" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit)
                        mode = dev.relaylyrics.client.studio.particles.ParticleSpec.parseMode(lit.value().asString());
                }
                case "origin" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit)
                        origin = dev.relaylyrics.client.studio.particles.ParticleSpec.parseOrigin(lit.value().asString());
                }
                case "count" -> {
                    Double n = tryFoldNumber(expr);
                    if (n != null) count = Math.clamp((int) Math.round(n), 1, 100);
                }
                case "rate" -> {
                    Double n = tryFoldNumber(expr);
                    if (n != null) { rate = Math.clamp(n, 0.1, 120.0); mode = dev.relaylyrics.client.studio.particles.ParticleSpec.Mode.CONTINUOUS; }
                }
                case "color" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit) {
                        String s = lit.value().asString();
                        if ("inherit".equalsIgnoreCase(s)) { inheritColor = true; colorRgb = null; }
                        else { inheritColor = false; colorRgb = ScriptValue.parseColor(lit.value(), expr.line(), expr.column()) & 0xFFFFFF; }
                    }
                }
                case "size" -> {
                    double[] pair = evalRangeOrScalar(expr, sizeStart, sizeEnd);
                    sizeStart = Math.clamp(pair[0], 0.01, 2.0);
                    sizeEnd = Math.clamp(pair[1], 0.0, 2.0);
                }
                case "lifetime" -> {
                    double[] pair = evalRangeOrScalar(expr, lifeMin, lifeMax);
                    lifeMin = Math.clamp(Math.min(pair[0], pair[1]), 0.05, 8.0);
                    lifeMax = Math.clamp(Math.max(pair[0], pair[1]), lifeMin, 8.0);
                }
                case "speed" -> {
                    double[] pair = evalRangeOrScalar(expr, speedMin, speedMax);
                    speedMin = Math.clamp(Math.min(pair[0], pair[1]), 0.0, 20.0);
                    speedMax = Math.clamp(Math.max(pair[0], pair[1]), speedMin, 20.0);
                }
                case "direction" -> {
                    if (expr instanceof ScriptAst.CallExpr c && "vec".equals(c.name()) && c.args().size() >= 3) {
                        Double x = tryFoldNumber(c.args().get(0));
                        Double y = tryFoldNumber(c.args().get(1));
                        Double z = tryFoldNumber(c.args().get(2));
                        if (x != null && y != null && z != null) { dirX = x; dirY = y; dirZ = z; }
                    }
                }
                case "spread" -> { Double n = tryFoldNumber(expr); if (n != null) spread = Math.clamp(n, 0.0, 4.0); }
                case "gravity" -> { Double n = tryFoldNumber(expr); if (n != null) gravity = Math.clamp(n, -20.0, 20.0); }
                case "rotation" -> {
                    double[] pair = evalRangeOrScalar(expr, rotStart, rotEnd);
                    rotStart = pair[0]; rotEnd = pair[1];
                }
                case "fade_in" -> { Double n = tryFoldNumber(expr); if (n != null) fadeIn = Math.clamp(n, 0.0, 2.0); }
                case "fade_out" -> { Double n = tryFoldNumber(expr); if (n != null) fadeOut = Math.clamp(n, 0.0, 4.0); }
                case "band" -> { if (expr instanceof ScriptAst.LiteralExpr lit) band = lit.value().asString(); }
                case "threshold" -> { Double n = tryFoldNumber(expr); if (n != null) threshold = Math.clamp(n, 0.05, 1.0); }
                case "seed" -> { Double n = tryFoldNumber(expr); if (n != null) seed = Math.round(n); }
                case "amplitude" -> { Double n = tryFoldNumber(expr); if (n != null) amplitude = Math.clamp(n, 0.0, 5.0); }
                case "frequency" -> { Double n = tryFoldNumber(expr); if (n != null) frequency = Math.clamp(n, 0.1, 20.0); }
                case "drag" -> { Double n = tryFoldNumber(expr); if (n != null) drag = Math.clamp(n, 0.0, 10.0); }
                case "scale_with_word" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) scaleWithWord = b.value();
                }
                case "always_visible" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) alwaysVisible = b.value();
                }
                case "see_through" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) seeThrough = b.value();
                }
                case "fullbright" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) fullbright = b.value();
                }
                case "beat_only" -> {
                    if (expr instanceof ScriptAst.LiteralExpr lit && lit.value() instanceof ScriptValue.Bool b) beatOnly = b.value();
                }
                case "beat_divisor" -> { Double n = tryFoldNumber(expr); if (n != null) beatDivisor = Math.clamp((int) Math.round(n), 1, 16); }
                default -> { }
            }
        }

        private static double[] evalRangeOrScalar(ScriptAst.Expr expr, double d0, double d1) {
            if (expr instanceof ScriptAst.CallExpr c && "range".equals(c.name()) && c.args().size() >= 2) {
                Double a = tryFoldNumber(c.args().get(0));
                Double b = tryFoldNumber(c.args().get(1));
                if (a != null && b != null) return new double[]{a, b};
            }
            Double s = tryFoldNumber(expr);
            return s != null ? new double[]{s, s} : new double[]{d0, d1};
        }

        dev.relaylyrics.client.studio.particles.ParticleSpec build() {
            return new dev.relaylyrics.client.studio.particles.ParticleSpec(
                    name, particle, scope, matchPattern, trigger, mode, origin,
                    count, rate, colorRgb, inheritColor,
                    sizeStart, sizeEnd, lifeMin, lifeMax, speedMin, speedMax,
                    dirX, dirY, dirZ, spread, gravity, rotStart, rotEnd,
                    fadeIn, fadeOut, band, threshold, seed,
                    targetWordIndex, amplitude, frequency, drag,
                    scaleWithWord, alwaysVisible, seeThrough, fullbright, beatOnly, beatDivisor);
        }
    }

    private static dev.relaylyrics.client.studio.reactive.WorldReactiveConfig compileWorldReactive(List<ScriptAst.Stmt> statements) {
        var rules = new ArrayList<dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.Rule>();
        boolean explicitDisabled = false;
        for (ScriptAst.Stmt stmt : statements) {
            if (stmt instanceof ScriptAst.PropAssignStmt p && "world".equals(p.target())) {
                if ("enabled".equals(p.property()) && p.value() instanceof ScriptAst.LiteralExpr lit
                        && lit.value() instanceof ScriptValue.Bool b && !b.value()) {
                    explicitDisabled = true;
                    continue;
                }
                rules.add(new dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.Rule("world." + p.property(), p.value()));
            }
        }
        if (explicitDisabled || rules.isEmpty()) {
            return dev.relaylyrics.client.studio.reactive.WorldReactiveConfig.EMPTY;
        }
        return new dev.relaylyrics.client.studio.reactive.WorldReactiveConfig(true, List.copyOf(rules));
    }
}
