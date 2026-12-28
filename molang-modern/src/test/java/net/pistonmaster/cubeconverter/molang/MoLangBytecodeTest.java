/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.molang;

import org.junit.jupiter.api.Test;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.ArrayValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.JavaValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.io.IOException;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Generated classes must produce the closures' results and side effects, with map or slot variables. */
class MoLangBytecodeTest {

    private static final List<String> VARIABLES = List.of("a", "b", "c", "zero", "s", "missing", "fn", "r", "k", "n");
    private static final List<String> SOURCES = List.of(
        "1 + 2 * 3 - 4 / 8",
        "10 / 0",
        "-v.a / 0 + v.a / v.zero",
        "v.a = 5; v.b = v.a * 2; return v.b + 1;",
        "v.a = 2; return v.a > 1 && v.b < 3 || v.missing;",
        "!v.a; -v.a; return !(v.a <= 1) ? -v.a : v.a >= 2;",
        "v.zero ? 1 : (v.a ? 2 : 3)",
        "v.unset ?? 7",
        "v.deep.chain.value ?? 3",
        "(v.deep.chain.value ?? v.a) + (q.answer(2, 3) ?? 1)",
        "t.i = 0; loop(10, { t.i = t.i + 1; t.i > 5 ? break; }); return t.i;",
        "loop(3, { v.n = (v.n ?? 0) + 1; continue; v.never = 1; }); return v.n;",
        "v.k = 0; loop(20000, { v.k = v.k + 1; }); return v.k;",
        "loop(2, { loop(3, { v.k = v.k + 1; }); }); return v.k;",
        "loop(v.a, { v.k = v.k + 2; }); return loop(1, { v.k = 3; });",
        "t.sum = 0; for_each(t.entry, array.numbers, { t.sum = t.sum + t.entry; t.entry > 2 ? break; }); return t.sum;",
        "for_each(v.item, array.numbers, { v.k = v.k + v.item; continue; v.never = 1; }); return v.k;",
        "array.numbers[q.answer(1, 1)] + array.numbers[-3] + array.numbers[17]",
        "q.answer(4, 5) * q.flag + q.name.length",
        "q.name == 'steve' ? 1 : 0; return 'abc' == 'abc';",
        "v.s = 'abc'; v.n = 11513291 * math.pow(2, 65); return (v.s == v.n) && (v.n != v.s);",
        "v.s = 'hello'; return v.s + v.zero;",
        "v.text = 'abc'; return v.text != 'abd';",
        "v.s == 'x' || v.s == 3",
        "math.sin(90) + math.clamp(v.a, 0, 3) + math.pi",
        "return math.pow(3, 2) + math.lerp(2, 6, 0.5) + math.max(1, v.n = 9) + v.n;",
        "math.lerprotate(10, 350, 0.5) + math.min_angle(-190) + math.ease_in_out_sine(0, 1, 0.3) + math.sign(-v.a)",
        "return (v.result = 4);",
        "return (t.x = 3);",
        "t.x = 1; t.x = t.x + 1; return t.x;",
        "t.x = 'text'; return t.x;",
        "c.owner.value + context.owner.value * 2",
        "this * 2 + 1",
        "v.a * (2 + 3) + ((1 < 2) ? 4 * 3 : 1 / 0)",
        "v.a ? { v.r = 1; v.s = 2; } : { v.r = 3; }; return v.r + (v.s ?? 0);",
        "v.zero ? { v.r = 1; } : { v.r = 3; v.q = 4; }; return v.r + v.q;",
        "{ v.scoped = 9; }; return v.scoped;",
        "v.zero ? { return 5; } : { v.after = 1; }; return 2;",
        "v.a ? { return v.a * 3; }; return 2;",
        "v.fn = q.answer; return v.fn;",
        "q.missing_query(1) + q.answer(0)",
        "v.a = v.a * 1.5; v.a = v.a - 0.25; return v.a;",
        "v.a = 1 / 0 * 0; v.b = math.sqrt(-1); return v.a + v.b;",
        "v.b = v.a; v.c = v.b; return v.c;",
        "v.missing",
        "v.missing + 1",
        "t.missing ?? t.other ?? 4",
        "loop(4, { v.k = v.k + 1; (v.k > 2 ? { break; }) ?? 0; }); return v.k;",
        "(v.a > 1 ? { return 9; }) ?? 0; return 1;",
        "q.answer(v.a, q.answer(1, 2)) > 30 ? q.flag : -q.flag",
        "v.a = 3; v.a;",
        "1; 2; 3;"
    );

    @Test
    void generatedDivisionPreservesTheSelectedRulesAndEvaluatesEachOperandOnce() throws IOException {
        final Scope scope = Scope.standard();
        final var eval = MoLangEngine.createReusableEvaluation(scope);
        final var source = "v.n = 0; return (v.n = v.n + 1) / -(v.n = v.n + 1);";
        for (final var version : List.of("1.19.50", "1.19.60")) {
            final var expression = MoLangEngine.parse(source, MoLangParser.Rules.forPack(version));
            assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) expression));
            assertEquals(version.equals("1.19.50") ? .5F : -.5F, eval.number(expression));
            assertEquals(2F, MoLangEngine.eval(scope, "v.n").getAsNumber());
        }
        final var tiny = MoLangEngine.parse("v.d = 0.0000001; return 1 / v.d;");
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) tiny));
        assertEquals(0F, eval.number(tiny));
    }

    @Test
    void repeatedEvaluationLoadsTheCompilerAndPreservesTheResult() throws Exception {
        final List<Expression> expression = MoLangEngine.parse("v.a * 1.5 + (v.missing ?? 2)");
        final var evaluation = MoLangEngine.createReusableEvaluation(scope(true));
        assertEquals(5F, evaluation.number(expression));
        final Class<?> initial = generatedClass(expression);
        for (int i = 0; i < 64; i++) {
            assertEquals(5F, evaluation.number(expression));
        }
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            while (generatedClass(expression) == initial) {
                Thread.sleep(10);
            }
        });
        assertTrue(generatedClass(expression).isHidden());
        assertEquals(5F, evaluation.number(expression));
    }

    @Test
    void generatedClassesMatchTheClosuresForEveryLoweredForm() throws IOException {
        for (final String source : SOURCES) {
            compare(source, false);
            compare(source, true);
        }
    }

    @Test
    void generatedEmptyArrayAccessEvaluatesTheIndexOnce() throws IOException {
        final Scope scope = scope(true);
        final var arrays = new MutableObjectBinding();
        arrays.set("empty", ArrayValue.of());
        scope.set("array", arrays);
        final var program = MoLangEngine.parse("v.n=0; v.x=array.empty[v.n=v.n+1]; return v.n+v.x;");
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) program));
        assertEquals(1F, MoLangEngine.eval(scope, program).getAsNumber());
    }

    @Test
    void generatesStatementsTooLargeForOneMethod() throws IOException {
        // One statement of 512 terms exceeds HotSpot's method size limit unless its parts get their own methods.
        compare("return " + sum(512, i -> "(v.a * 0.5 + t.x * v.b - math.pow(v.c, 2) + " + i + ")") + ";", true);
        compare("t.x = 2; v.r = " + sum(256, i -> "(v.a > " + i + " ? v.b * " + i + " : (v.c ?? 1) / v.zero)") + "; return v.r;", false);
        compare("loop(3, { v.k = (v.k ?? 0) + " + sum(128, i -> "(v.a + " + i + ")") + "; v.k > 9999 ? { break; }; }); return v.k;", true);
    }

    @Test
    void listsThatDifferOnlyInNumbersShareOneClassAndKeepTheirNumbers() throws Exception {
        final List<Expression> first = MoLangEngine.parse("v.a * 1.5 + (v.missing ?? 2)");
        final List<Expression> second = MoLangEngine.parse("v.a * 0.25 + (v.missing ?? 7)");
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) first));
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) second));
        assertSame(generatedClass(first), generatedClass(second));
        final var evaluation = MoLangEngine.createReusableEvaluation(scope(true));
        assertEquals(5F, evaluation.number(first));
        assertEquals(7.5F, evaluation.number(second));
    }

    private static Class<?> generatedClass(final List<Expression> expressions) throws ReflectiveOperationException {
        final Field compiled = MoLangControlFlow.Lowered.class.getDeclaredField("compiled");
        compiled.setAccessible(true);
        return ((Object[]) compiled.get(expressions))[0].getClass();
    }

    private static String sum(final int count, final IntFunction<String> term) {
        List<String> terms = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            terms.add(term.apply(index));
        }
        while (terms.size() > 1) {
            final List<String> pairs = new ArrayList<>();
            for (int index = 0; index < terms.size(); index += 2) {
                pairs.add(index + 1 < terms.size() ? "(" + terms.get(index) + " + " + terms.get(index + 1) + ")" : terms.get(index));
            }
            terms = pairs;
        }
        return terms.getFirst();
    }

    @Test
    void generatedArithmeticCombinesCoefficientsBeforeReadingVariables() throws IOException {
        for (final boolean slotted : List.of(false, true)) {
            final var program = MoLangEngine.parse("v.a=1; v.s='armor'; return v.a+16777216-16777216==1"
                    + " && v.a+math.pow(2,24)-16777216==1 && v.s*2*0.5=='armor' && v.s+math.abs(0)=='armor';");
            assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) program));
            assertEquals(1F, MoLangEngine.eval(scope(slotted), program).getAsNumber());
        }
    }

    @Test
    void generatedMathOnlyClearsDomainErrorsOnVariableStores() throws IOException {
        for (final boolean slotted : List.of(false, true)) {
            final Scope scope = scope(slotted);
            final var program = MoLangEngine.parse("v.a=math.sqrt(-1); v.b=math.inverse_lerp(1,1,2); "
                    + "return math.sqrt(-1)!=0 && v.a==0 && v.b==0 && math.mod(1,v.zero)==0 && math.copy_sign(1,-v.zero)==1;");
            assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) program));
            assertEquals(1F, MoLangEngine.eval(scope, program).getAsNumber());
        }
    }

    @Test
    void generatedClassesMatchTheClosuresForRandomExpressions() throws IOException {
        final Random random = new Random(0x6D6F6C616E67L);
        int compared = 0;
        while (compared < 4000) {
            final String source = new Generator(random).program();
            try {
                MoLangEngine.parse(source);
            } catch (final IOException | RuntimeException invalid) {
                continue;
            }
            compare(source, compared % 2 == 0);
            compared++;
        }
    }

    private static void compare(final String source, final boolean slotted) throws IOException {
        final List<Expression> closures = MoLangEngine.parse(source);
        final List<Expression> generated = MoLangEngine.parse(source);
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) generated), source);
        final Scope closureScope = scope(slotted);
        final Scope generatedScope = scope(slotted);
        final var closure = MoLangEngine.createReusableEvaluation(closureScope);
        final var compiled = MoLangEngine.createReusableEvaluation(generatedScope);
        // Later runs read what earlier runs stored, and the numeric entry must agree with the value entry.
        for (int run = 0; run < 3; run++) {
            final String expected;
            final String actual;
            if (run == 1) {
                expected = outcome(() -> NumberValue.of(closure.number(closures, 1.5F)));
                actual = outcome(() -> NumberValue.of(compiled.number(generated, 1.5F)));
            } else {
                expected = outcome(() -> closure.eval(closures, 1.5F));
                actual = outcome(() -> compiled.eval(generated, 1.5F));
            }
            assertEquals(expected, actual, source + " (run " + run + ", slotted " + slotted + ")");
            assertEquals(variables(closureScope), variables(generatedScope), source + " variables (run " + run + ", slotted " + slotted + ")");
        }
    }

    @Test
    void generatedArrowsReadTheOwnerBoundForEachItem() throws IOException {
        final var script = MoLangEngine.parse("v.a+c.owner->v.a");
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) script));
        final Scope item = scope(true);
        final var evaluation = MoLangEngine.createReusableEvaluation(item);
        for (final int value : List.of(5, 3)) {
            final Scope actor = Scope.standard();
            ((ObjectValue) actor.get("v")).set("a", Value.of(value));
            ((ObjectValue) item.get("c")).set("owner", new JavaValue(actor, Map.of("variable.a", "public")));
            assertEquals(2 + value, evaluation.number(script));
        }
    }

    private static String outcome(final Supplier<Value> evaluation) {
        try {
            return describe(evaluation.get());
        } catch (final RuntimeException failure) {
            return failure.getClass().getName();
        }
    }

    private static String describe(final Value value) {
        return switch (value) {
            case NumberValue number -> "number " + number.value();
            case StringValue string -> "string " + string.value();
            case ArrayValue array -> "array " + array.values().length;
            case Function<?> _ -> "function";
            case null -> "null";
            default -> value.getClass().getSimpleName();
        };
    }

    private static List<String> variables(final Scope scope) {
        final List<String> result = new ArrayList<>();
        final ObjectValue variables = (ObjectValue) scope.get("variable");
        for (final String name : VARIABLES) {
            final ObjectProperty property = variables.getProperty(name);
            result.add(name + "=" + (property == null ? "unset" : describe(property.value())));
        }
        return result;
    }

    @Test
    void generatedFieldWritesPreserveSiblingsAndSnapshotsInBothVariableStores() throws IOException {
        final var program = MoLangEngine.parse("v.obj.x=1; v.obj=8; v.obj.nested.y=2; t.copy=v.obj; "
                + "for_each(v.obj.item,array.numbers,{v.obj.x=v.obj.x+v.obj.item;}); "
                + "return t.copy==8 && t.copy.x==1 && t.copy.nested.y==2 && v.obj.x==11 && v.obj.item==4;");
        assertTrue(MoLangBytecode.compile((MoLangControlFlow.Lowered) program));
        for (final boolean slotted : List.of(false, true)) {
            assertEquals(1F, MoLangEngine.eval(scope(slotted), program).getAsNumber());
        }
    }

    private static Scope scope(final boolean slotted) {
        final Scope scope = Scope.create();
        final MutableObjectBinding variables = slotted ? new MoLangEngine.Temporaries() : new MutableObjectBinding();
        variables.set("a", NumberValue.of(2));
        variables.set("zero", NumberValue.zero());
        variables.set("s", StringValue.of("x"));
        scope.set("variable", variables);
        scope.set("v", variables);
        final MutableObjectBinding query = new MutableObjectBinding();
        query.set("answer", (Function<Object>) (_, arguments) -> {
            final float first = arguments.next().eval().getAsNumber();
            final float second = arguments.next().eval().getAsNumber();
            return NumberValue.of(first * 10 + second);
        });
        query.set("flag", NumberValue.one());
        query.set("name", StringValue.of("steve"));
        scope.set("query", query);
        scope.set("q", query);
        final MutableObjectBinding arrays = new MutableObjectBinding();
        arrays.set("numbers", ArrayValue.of(new Value[]{NumberValue.of(1), NumberValue.of(2), NumberValue.of(3), NumberValue.of(4)}));
        scope.set("array", arrays);
        final MutableObjectBinding owner = new MutableObjectBinding();
        owner.set("value", NumberValue.of(6));
        final MutableObjectBinding context = new MutableObjectBinding();
        context.set("owner", owner);
        scope.set("context", context);
        scope.set("c", context);
        scope.set("math", MoLangMath.extend((ObjectValue) Scope.standard().get("math")));
        return scope;
    }

    /** Random programs over the forms the lowering produces, with a few names so reads find earlier writes. */
    private static final class Generator {

        private static final String[] READS = {"v.a", "v.b", "v.c", "v.zero", "v.s", "v.missing", "t.x", "t.y", "c.owner.value",
            "q.flag", "q.answer(1, 2)", "array.numbers[v.a]", "this", "math.pi", "v.deep.m"};
        private static final String[] TARGETS = {"v.a", "v.b", "v.c", "v.r", "v.k", "t.x", "t.y"};
        private static final String[] BINARY = {"+", "-", "*", "/", "<", "<=", ">", ">=", "==", "!=", "&&", "||", "??"};
        private static final String[] MATH = {"math.sin(%s)", "math.abs(%s)", "math.floor(%s)", "math.clamp(%s, 0, %s)",
            "math.lerp(%s, %s, 0.25)", "math.pow(%s, 2)", "math.min(%s, %s)", "math.mod(%s, 3)", "math.sqrt(%s)", "math.lerprotate(%s, %s, 0.5)"};
        private final Random random;
        private int loops;

        private Generator(final Random random) {
            this.random = random;
        }

        private String program() {
            final StringBuilder program = new StringBuilder();
            final int count = 1 + this.random.nextInt(4);
            for (int index = 0; index < count; index++) {
                program.append(this.statement(0)).append(' ');
            }
            if (this.random.nextBoolean()) {
                program.append("return ").append(this.expression(0)).append(';');
            }
            return program.toString().trim();
        }

        private String statement(final int depth) {
            final int choice = this.random.nextInt(depth > 2 ? 3 : 9);
            return switch (choice) {
                case 0, 1 -> this.pick(TARGETS) + " = " + this.expression(depth + 1) + ";";
                case 2 -> this.expression(depth + 1) + ";";
                case 3 -> "loop(" + this.random.nextInt(5) + ", " + this.block(depth + 1, true) + ");";
                case 4 -> "for_each(t.e, array.numbers, " + this.block(depth + 1, true) + ");";
                case 5 -> this.expression(depth + 1) + " ? " + this.block(depth + 1, false) + " : " + this.block(depth + 1, false) + ";";
                case 6 -> this.expression(depth + 1) + " ? " + this.block(depth + 1, false) + ";";
                case 7 -> this.loops > 0 ? (this.random.nextBoolean() ? "break;" : "continue;") : "v.k = v.k + 1;";
                default -> this.block(depth + 1, false) + ";";
            };
        }

        private String block(final int depth, final boolean loop) {
            if (loop) {
                this.loops++;
            }
            final StringBuilder block = new StringBuilder("{ ");
            final int count = 1 + this.random.nextInt(3);
            for (int index = 0; index < count; index++) {
                block.append(this.statement(depth)).append(' ');
            }
            if (loop) {
                this.loops--;
            }
            return block.append('}').toString();
        }

        private String expression(final int depth) {
            final int choice = this.random.nextInt(depth > 3 ? 3 : 10);
            return switch (choice) {
                case 0 -> this.number();
                case 1, 2 -> this.pick(READS);
                case 3, 4 -> "(" + this.expression(depth + 1) + " " + this.pick(BINARY) + " " + this.expression(depth + 1) + ")";
                case 5 -> (this.random.nextBoolean() ? "!" : "-") + this.expression(depth + 1);
                case 6 -> "(" + this.expression(depth + 1) + " ? " + this.expression(depth + 1) + " : " + this.expression(depth + 1) + ")";
                case 7 -> String.format(this.pick(MATH), this.expression(depth + 1), this.expression(depth + 1));
                case 8 -> "(" + this.pick(TARGETS) + " = " + this.expression(depth + 1) + ")";
                default -> this.random.nextBoolean() ? "'x'" : "q.answer(" + this.expression(depth + 1) + ", " + this.number() + ")";
            };
        }

        private String number() {
            return switch (this.random.nextInt(4)) {
                case 0 -> "0";
                case 1 -> "1";
                case 2 -> Integer.toString(this.random.nextInt(7) - 3);
                default -> String.format(Locale.ROOT, "%.2f", this.random.nextFloat() * 4 - 2);
            };
        }

        private String pick(final String[] values) {
            return values[this.random.nextInt(values.length)];
        }

    }

}
