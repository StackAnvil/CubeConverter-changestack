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

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import net.pistonmaster.cubeconverter.molang.parser.ParseException;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class MoLangMathTest {

    @Test
    void libraryMathKeepsTheLibraryResultsWithoutItsReflectiveCalls() throws Exception {
        final Object[][] calls = {
            {"abs", -2.5F}, {"acos", .5F}, {"asin", .5F}, {"atan", 2F}, {"atan2", 1F, -1F}, {"ceil", 1.2F},
            {"copy_sign", 3F, -1F}, {"cos", 60F}, {"exp", 1.5F}, {"floor", -1.2F}, {"hermite_blend", .3F},
            {"lerp", 2F, 6F, .25F}, {"ln", 10F}, {"max", 2F, 7F}, {"min", 2F, 7F}, {"mod", -7F, 3F},
            {"pow", .7F, 2F}, {"round", 2.5F}, {"sin", 36F}, {"sqrt", 2F}, {"trunc", -2.7F}, {"d2r", 180F},
            {"r2d", 1F}
        };
        final ObjectValue library = (ObjectValue) Scope.standard().get("math");
        final Scope scope = Scope.create();
        final MutableObjectBinding variables = new MutableObjectBinding();
        scope.set("v", variables);
        scope.set("math", library);
        for (final Object[] call : calls) {
            final String name = (String) call[0];
            final float[] arguments = new float[call.length - 1];
            final StringBuilder source = new StringBuilder("math.").append(name).append('(');
            for (int index = 0; index < arguments.length; index++) {
                arguments[index] = (Float) call[index + 1];
                // Variable operands keep the call out of constant folding.
                variables.set("a" + index, Value.of(arguments[index]));
                source.append(index == 0 ? "" : ", ").append("v.a").append(index);
            }
            final String expression = source.append(')').toString();
            assertEquals(library(library, name, arguments), MoLangEngine.eval(scope, expression).getAsNumber(), expression);
        }
        variables.set("n", Value.of(1F));
        assertThrows(ParseException.class, () -> MoLangEngine.eval(scope, "v.n = 2; return math.max(1, 2, v.n = 9);"));
        assertEquals(1F, variables.get("n").getAsNumber(), "an invalid call prevents the script from running");
    }

    @SuppressWarnings("unchecked")
    private static float library(final ObjectValue math, final String name, final float... values) {
        final Function<Object> function = (Function<Object>) math.getProperty(name).value();
        return function.evaluate(null, new Function.Arguments() {
            private int next;

            @Override
            public Function.Argument next() {
                final int index = this.next++;
                return new Function.Argument() {
                    @Override
                    public Expression expression() {
                        return null;
                    }

                    @Override
                    public Value eval() {
                        return index < values.length ? NumberValue.of(values[index]) : NumberValue.zero();
                    }
                };
            }

            @Override
            public int length() {
                return values.length;
            }
        }).getAsNumber();
    }

    @Test
    void reducesHalfTurnsAndLargeFiniteAnglesWithoutIteration() {
        assertTimeoutPreemptively(Duration.ofSeconds(2), () -> {
            assertEquals(-180F, MoLangMath.minAngle(180F));
            assertEquals(-180F, MoLangMath.minAngle(-180F));
            assertEquals(-180F, MoLangMath.minAngle(540F));
            assertEquals(0F, MoLangMath.minAngle(-720F));
            assertEquals(-60F, MoLangMath.minAngle(1E30F));
            assertEquals(60F, MoLangMath.minAngle(-1E30F));
            assertTrue(Float.isFinite(MoLangMath.minAngle(Float.MAX_VALUE)));
            assertTrue(Float.isFinite(MoLangMath.minAngle(-Float.MAX_VALUE)));
        });
    }

    @Test
    void preservesDirectedEndpointsWrapsTiesAndAllowsExtrapolation() throws Exception {
        final float[][] cases = {
            {90F, 0F, 0F, 90F}, {90F, 0F, .25F, 67.5F}, {90F, 0F, 1F, 0F},
            {350F, 10F, .5F, 360F}, {10F, 350F, .5F, 0F}, {0F, 180F, .5F, -90F},
            {180F, 0F, .5F, 90F}, {90F, 0F, 2F, -90F}, {720F, -90F, 1F, 630F}
        };
        for (float[] row : cases) {
            assertEquals(row[3], MoLangMath.lerpRotate(row[0], row[1], row[2]));
        }
        final Scope scope = Scope.standard();
        final MutableObjectBinding variables = new MutableObjectBinding();
        scope.set("v", variables);
        assertEquals(1.25F, MoLangEngine.eval(scope,
                "v.n=0; return math.lerprotate(v.n=v.n+1,v.n=v.n+1,(v.n=v.n+1)/12);").getAsNumber());
        assertEquals(3F, variables.get("n").getAsNumber());
        assertEquals(-180F, MoLangEngine.eval(scope, "math.min_angle(180)").getAsNumber());
        assertEquals(.25F, MoLangEngine.eval(scope, "math.ease_in_quad(0,1,0.5)").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "math.inverse_lerp(5,7,9)").getAsNumber());
        assertEquals(3F, MoLangEngine.eval(scope, "math.abs(-3)").getAsNumber());
    }

    @Test
    void roundsDegreeConversionsToFloatBeforeUsingTheResult() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(-8.742278E-8F, MoLangEngine.eval(scope, "math.sin(180)").getAsNumber());
        assertEquals(16777215F / 33554432, MoLangEngine.eval(scope, "v.a=60; return math.cos(v.a);").getAsNumber());
        assertEquals(7590385F / 262144, MoLangEngine.eval(scope, "math.acos(0.875)").getAsNumber());
        assertEquals(9547261F / 524288, MoLangEngine.eval(scope, "math.asin(0.3125)").getAsNumber());
        assertEquals(5398321F / 131072, MoLangEngine.eval(scope, "math.atan(0.875)").getAsNumber());
        assertEquals(4195009F / 131072, MoLangEngine.eval(scope, "math.atan2(0.3125, 0.5)").getAsNumber());
    }

    @Test
    void comparesMathDomainErrorsBeforeAndAfterAssignment() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(0F, MoLangEngine.eval(scope, "math.sqrt(-1) == 0").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.sqrt(-1) != math.sqrt(-1)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.clamp(math.sqrt(-1), 1, 2)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.inverse_lerp(1,1,2) > 1e38").getAsNumber());
        final var script = MoLangEngine.parse("v.x=math.sqrt(-1); v.y=math.inverse_lerp(1,1,2); return v.x==0 && v.y==0;");
        assertEquals(1F, MoLangEngine.eval(scope, script).getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, new ArrayList<>(script)).getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.ln(0) < -1e38").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.acos(2) != math.acos(2)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.pow(-1,0.5) != 0").getAsNumber());
    }

    @Test
    void distinguishesRuntimeAndConstantMathOperands() throws Exception {
        final Scope scope = Scope.standard();
        MoLangEngine.eval(scope, "v.zero=0; v.one=1; v.n=-1;");
        assertEquals(1F, MoLangEngine.eval(scope, "math.mod(1,0) != 0").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.mod(1,v.zero)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.mod(1,v.one-v.one) != 0").getAsNumber());
        assertEquals(8F, MoLangEngine.eval(scope, "v.missing-v.missing+8").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.min(1,math.sqrt(v.n))").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.max(math.sqrt(v.n),v.one)").getAsNumber());
        assertTrue(Float.isNaN(MoLangEngine.eval(scope, "math.max(v.one,math.sqrt(v.n))").getAsNumber()));
    }

    @Test
    void copiesTheSignOfLiteralZeroButTreatsRuntimeZeroAsPositive() throws Exception {
        final Scope scope = Scope.standard();
        final var literal = MoLangEngine.parse("math.copy_sign(1, -0.0)");
        assertEquals(-1F, MoLangEngine.eval(scope, literal).getAsNumber());
        assertEquals(-1F, MoLangEngine.eval(scope, new ArrayList<>(literal)).getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "v.z=0; return math.copy_sign(1, -v.z);").getAsNumber());
    }

    @Test
    void combinesConstantsAroundOneRuntimeValueBeforeRounding() throws Exception {
        final Scope scope = Scope.standard();
        MoLangEngine.eval(scope, "v.x=1; v.big=16777216; v.z=0;");
        final String[] expressions = {
                "v.x+16777216-16777216", "16777216+v.x-16777216", "v.x*16777216+1-16777216",
                "(v.x+16777216)*2*0.5-16777216", "v.x+math.pow(2,24)-16777216",
                "v.x+v.big-v.big", "v.x+v.big+v.z-v.big"
        };
        for (final String source : expressions) {
            final var program = MoLangEngine.parse(source);
            assertEquals(1F, MoLangEngine.eval(scope, program).getAsNumber(), source);
            assertEquals(1F, MoLangEngine.eval(scope, new ArrayList<>(program)).getAsNumber(), source);
        }
        assertEquals(2F, MoLangEngine.eval(scope, "(v.x+16777216)*2-33554432").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "(v.x+16777216)/2-8388608").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "v.x+16777216+v.z-16777216").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "v.x+3-v.x").getAsNumber());
        assertEquals(4F, MoLangEngine.eval(scope, "v.x*2+3-v.x").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "(v.x+v.big)*2-2*variable.BIG").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "(v.x+v.big)-(v.big-v.x)").getAsNumber());
    }

    @Test
    void onlyRuntimeDividendsWithConstantDivisorsUseFloatReciprocals() throws Exception {
        final Scope scope = Scope.standard();
        MoLangEngine.eval(scope, "v.x=3; v.y=7;");
        assertEquals(3F / 7F, MoLangEngine.eval(scope, "3/7").getAsNumber());
        assertEquals(3F / 7F, MoLangEngine.eval(scope, "v.x/v.y").getAsNumber());
        assertEquals(3F * (1F / 7F), MoLangEngine.eval(scope, "v.x/7").getAsNumber());
        assertEquals(3F * (1F / 7F), MoLangEngine.eval(scope, "v.x/(3+4)").getAsNumber());
    }

    @Test
    void anIdentityOperationPreservesTheOriginalValueAndItsType() throws Exception {
        final Scope scope = Scope.standard();
        MoLangEngine.eval(scope, "v.name='armor'; v.zero=0;");
        for (final String source : List.of("v.name+0", "v.name-1+1", "v.name*4*0.25", "-(-v.name)",
                "(v.name+1)*2*0.5-1", "2*v.name-v.name", "v.name*math.abs(-1)", "v.name+v.zero-v.zero")) {
            final var program = MoLangEngine.parse(source);
            assertEquals("armor", MoLangEngine.eval(scope, program).getAsString(), source);
            assertEquals("armor", MoLangEngine.eval(scope, new ArrayList<>(program)).getAsString(), source);
        }
        assertFalse(MoLangEngine.eval(scope, "v.name/1").isString());
        assertFalse(MoLangEngine.eval(scope, "(v.name*2)/2").isString());
        assertFalse(MoLangEngine.eval(scope, "v.name/2*2").isString());
        assertFalse(MoLangEngine.eval(scope, "v.name+v.zero").isString());
    }

    @Test
    void combinedWeightsReadTheMathConstantFromTheEvaluatingScope() throws Exception {
        final var program = MoLangEngine.parse("v.name='armor';return v.name*math.pi+1-1;");
        final Scope scope = Scope.standard();
        final MutableObjectBinding math = new MutableObjectBinding();
        scope.set("math", math);
        math.set("pi", Value.of(1F));
        assertEquals("armor", MoLangEngine.eval(scope, program).getAsString());
        math.set("pi", Value.of(2F));
        assertFalse(MoLangEngine.eval(scope, program).isString());
    }

    @Test
    void arithmeticDoesNotCancelCallsOrMoveReadsAcrossWrites() throws Exception {
        final Scope scope = Scope.standard();
        final MutableObjectBinding queries = new MutableObjectBinding();
        final int[] count = {0};
        queries.set("next", (Function<Object>) (ctx, args) -> Value.of(count[0] += (int) args.next().eval().getAsNumber()));
        scope.set("q", queries);
        assertEquals(-1F, MoLangEngine.eval(scope, "q.next(1)+16777216-16777216-q.next(1)").getAsNumber());
        assertEquals(2, count[0]);
        assertEquals(0F, MoLangEngine.eval(scope, "q.next(1)*0").getAsNumber());
        assertEquals(3, count[0]);
        assertEquals(1F, MoLangEngine.eval(scope, "v.x=1; return v.x+(v.x=4)-v.x;").getAsNumber());
    }

    @Test
    void preservesLargeRandomIntegerBounds() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(1e30F, MoLangEngine.eval(scope, "math.random_integer(1e30, 1e30)").getAsNumber());
        assertEquals(-1e30F, MoLangEngine.eval(scope, "math.random_integer(-1e30, -1e30)").getAsNumber());
        final float large = MoLangEngine.eval(scope, "math.random_integer(1e31, 1e30)").getAsNumber();
        assertTrue(large >= 1e30F && large <= 1e31F);
        assertEquals(6e9F, MoLangEngine.eval(scope, "math.die_roll_integer(3, 2e9, 2e9)").getAsNumber());
    }

    @Test
    void standardMathBindingsUseTheSameAngleAndRangeRulesAsCompiledCalls() {
        final ObjectValue math = (ObjectValue) Scope.standard().get("math");
        assertEquals(-180F, library(math, "min_angle", 180F));
        assertEquals(0F, library(math, "lerprotate", 90F, 0F, 1F));
        assertEquals(1F, library(math, "sign", 0F));
        assertEquals(2F, library(math, "clamp", 5F, 3F, 2F));
        assertEquals(1F, library(math, "die_roll", 1.5F, 1F, 1F));
    }

    @Test
    void truncatesIntegerRollCountsAndFloorsTheBounds() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(4F, MoLangEngine.eval(scope, "math.die_roll_integer(2.5, 2, 2)").getAsNumber());
        assertEquals(-6F, MoLangEngine.eval(scope, "math.die_roll_integer(3, -1.2, -1.2)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.die_roll_integer(0.99, 3, 3)").getAsNumber());
    }

    @Test
    void testsTheUpperBoundFirstForInvertedClamps() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(3F, MoLangEngine.eval(scope, "math.clamp(1, 3, 2)").getAsNumber());
        assertEquals(3F, MoLangEngine.eval(scope, "v.x = 2; return math.clamp(v.x, 3, 2);").getAsNumber());
        assertEquals(2F, MoLangEngine.eval(scope, "math.clamp(2.5, 3, 2)").getAsNumber());
    }

    @Test
    void matchesNativeSignClampAndDieRollEdges() throws Exception {
        final Scope scope = Scope.standard();
        assertEquals(1F, MoLangEngine.eval(scope, "math.sign(0)").getAsNumber());
        assertEquals(-1F, MoLangEngine.eval(scope, "math.sign(-0.5)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.clamp(5, 10, 0)").getAsNumber());
        assertEquals(1F, MoLangEngine.eval(scope, "math.die_roll(1.5, 1, 1)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "math.die_roll(-1, 1, 1)").getAsNumber());
        assertEquals(0F, MoLangEngine.eval(scope, "1 / 0").getAsNumber());
    }

    @Test
    void clampsOutwardRandomIntegersToFractionalBounds() throws Exception {
        assertEquals(1.7F, MoLangMath.randomInteger(1.7F, 3.2F, 1L));
        assertEquals(2F, MoLangMath.randomInteger(1.7F, 3.2F, 2L));
        assertEquals(3.2F, MoLangMath.randomInteger(1.7F, 3.2F, 4L));
        final Scope scope = Scope.standard();
        final Set<Float> seen = new HashSet<>();
        for (int i = 0; i < 400; i++) {
            seen.add(MoLangEngine.eval(scope, "math.random_integer(3.2, 1.7)").getAsNumber());
        }
        assertEquals(Set.of(1.7F, 2F, 3F, 3.2F), seen);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_ANGLES", matches = ".+")
    void matchesNativeConstantAndRuntimeAngleCases() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_ANGLES")))).getAsJsonObject();
        final Scope scope = Scope.standard();
        final MutableObjectBinding queries = new MutableObjectBinding();
        scope.set("q", queries);
        final var angleProgram = MoLangEngine.parse("math.min_angle(q.a)");
        final var rotationProgram = MoLangEngine.parse("math.lerprotate(q.a,q.b,q.t)");
        for (var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final var args = row.getAsJsonArray("arguments");
            final float a = args.get(0).getAsFloat();
            final boolean rotation = args.size() == 3;
            final float b = rotation ? args.get(1).getAsFloat() : 0F;
            final float t = rotation ? args.get(2).getAsFloat() : 0F;
            final float expected = Float.intBitsToFloat((int) row.get("resultBits").getAsLong());
            final float result = rotation ? MoLangMath.lerpRotate(a, b, t) : MoLangMath.minAngle(a);
            assertEquals(Float.floatToIntBits(expected), Float.floatToIntBits(result), row.toString());
            queries.set("a", Value.of(a));
            queries.set("b", Value.of(b));
            queries.set("t", Value.of(t));
            assertEquals(Float.isFinite(expected) ? (expected == 0F ? 0F : expected) : 0F,
                    MoLangEngine.eval(scope, rotation ? rotationProgram : angleProgram).getAsNumber(), row.toString());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "STACKANVIL_MOLANG_EASING", matches = ".+")
    void exposesNativeEasingToProtocolControllerEvaluation() throws Exception {
        final var fixture = JsonParser.parseString(Files.readString(Path.of(System.getenv("STACKANVIL_MOLANG_EASING")))).getAsJsonObject();
        final Scope scope = Scope.standard();
        final MutableObjectBinding queries = new MutableObjectBinding();
        scope.set("q", queries);
        final var programs = new HashMap<String, List<Expression>>();
        for (var element : fixture.getAsJsonArray("cases")) {
            final var row = element.getAsJsonObject();
            final String name = row.get("name").getAsString();
            if (!programs.containsKey(name)) {
                programs.put(name, MoLangEngine.parse(name + "(q.a,q.b,q.t)"));
            }
            final var args = row.getAsJsonArray("arguments");
            queries.set("a", Value.of(args.get(0).getAsFloat()));
            queries.set("b", Value.of(args.get(1).getAsFloat()));
            queries.set("t", Value.of(args.get(2).getAsFloat()));
            final float expected = row.get("result").isJsonNull() ? 0F : row.get("result").getAsFloat();
            assertEquals(expected, MoLangEngine.eval(scope, programs.get(name)).getAsNumber(),
                    8 * Math.ulp(expected) + .00001F, row.toString());
        }
        assertEquals(31, programs.size());
    }

}
