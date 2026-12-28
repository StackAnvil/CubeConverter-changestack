/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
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

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.Expression;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ParticleTest {
    @Test void authoredEffectsPreserveExtensionComponentsAndDoNotRequireAGameVersion() throws IOException {
        var document = JsonParser.parseString("""
                {"format_version":"1.10.0","particle_effect":{
                  "description":{"identifier":"demo:spark","basic_render_parameters":{"material":"particles_alpha","texture":"textures/spark"}},
                  "components":{"demo:custom":{"count":7}},"events":{"burst":{"expression":"v.x=1;"}}}}
                """).getAsJsonObject();
        var effect = ParticleDefinition.read(document);
        assertEquals("demo:spark", effect.identifier());
        assertEquals(7, effect.components().getAsJsonObject("demo:custom").get("count").getAsInt());
        assertTrue(effect.events().has("burst"));
        assertTrue(effect.curves().isEmpty());
        document.getAsJsonObject("particle_effect").addProperty("curves", false);
        assertThrows(IOException.class, () -> ParticleDefinition.read(document));
    }

    @Test void curveSizeIsNotAFormatRestriction() throws IOException {
        var nodes = new JsonArray();
        for (int i = 0; i <= 256; i++) nodes.add(i);
        var curve = new JsonObject();
        curve.addProperty("type", "linear");
        curve.addProperty("input", .5);
        curve.add("nodes", nodes);
        var curves = new JsonObject();
        for (int i = 0; i <= 128; i++) curves.add("variable.c" + i, curve);
        var bound = ParticleCurves.<Map<String, Float>>read(curves, (source, fallback) -> fail(),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<String, Float>();
        bound.apply(variables);
        assertEquals(128F, variables.get("c128"));
    }

    @Test void bezierChainUsesSortedTimesAndIgnoresHorizontalRange() throws IOException {
        var document = JsonParser.parseString("""
                {"particle_effect":{"description":{"identifier":"demo:chain"},"components":{},
                  "curves":{"variable.height":{"type":"bezier_chain","input":0.5,"horizontal_range":10,
                    "nodes":{"1":{"value":"4","slope":"0"},"0":{"value":"2","slope":"0"}}}}}}
                """).getAsJsonObject();
        var effect = ParticleDefinition.read(document);
        var curves = ParticleCurves.<Map<String, Float>>read(effect.curves(), (source, fallback) -> fail(),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<String, Float>();
        curves.apply(variables);
        assertEquals(3F, variables.get("height"));
    }

    @Test void laterCurvesReadEarlierVariablesAndEmptyChainsKeepTheirValue() throws IOException {
        var curves = ParticleCurves.<Map<String, Float>>read(JsonParser.parseString("""
                {"v.b":{"type":"bezier","nodes":[0,0,1,1],"input":"a"},
                 "v.a":{"type":"linear","nodes":[0,2],"input":0.25},
                 "variable.c":{"type":"bezier_chain","nodes":{}}}
                """), (source, fallback) -> variables -> variables.getOrDefault(source, fallback),
                key -> (variables, value) -> variables.put(key, value));
        var variables = new HashMap<>(Map.of("c", 2F));
        curves.apply(variables);
        assertEquals(Map.of("a", .5F, "b", .5F, "c", 2F), variables);
    }

    @Test
    void curveAliasesConflictBeforeAnyHostCodeRuns() {
        var input = JsonParser.parseString("""
                {"v.Speed":{"type":"linear","nodes":["q.start",1]},
                 "VARIABLE.speed":{"type":"linear","nodes":[0,1]}}
                """);
        assertThrows(IOException.class, () -> ParticleCurves.read(input,
                (source, fallback) -> fail("Compiled invalid document"), name -> fail("Bound invalid document")));
    }

    @Test
    void versionedEffectsOnlyPublishTheExactVariableNamesVisibleToBedrock() throws IOException {
        var values = sample("1.26.70", """
                {"v.short":{"type":"linear","input":1,"nodes":[0,1]},
                 "VARIABLE.upper":{"type":"linear","input":1,"nodes":[0,2]},
                 "variable.Mixed":{"type":"linear","input":1,"nodes":[0,3]},
                 "other":{"type":"linear","input":1,"nodes":[0,4]},
                 "variable.visible":{"type":"linear","input":1,"nodes":[0,5]}}
                """);
        assertEquals(Map.of("visible", 5F), values);
    }

    @Test
    void sharedBezierFieldsTakePrecedenceStartingAtTheTypedParticleFormat() throws IOException {
        String curves = """
                {"variable.height":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":7,"right_value":2,"left_value":0,"slope":0},
                           "1":{"value":7,"left_value":4,"right_value":9,"slope":0}}},
                 "variable.bend":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":0,"slope":0,"right_slope":24},
                           "1":{"value":0,"slope":0,"left_slope":0}}}}
                """;
        assertEquals(Map.of("height", 3F, "bend", 3F), sample("1.20.79", curves));
        assertEquals(Map.of("height", 7F, "bend", 0F), sample("1.20.80", curves));
    }

    @Test
    void typedBezierChainsUseBothEndsOfEachSegmentAndIgnoreHorizontalRange() throws IOException {
        var values = sample("1.26.70", """
                {"variable.height":{"type":"bezier_chain","input":1.5,"horizontal_range":10,
                  "nodes":{"2":{"value":8},"0":{"value":0},"1":{"value":4}}},
                 "variable.split":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"left_value":9,"right_value":2,"left_slope":0,"right_slope":0},
                           "1":{"left_value":4,"right_value":8,"slope":0}}}}
                """);
        assertEquals(Map.of("height", 6F, "split", 3F), values);
    }

    @Test
    void typedParticleNodesRejectQuotedCoordinatesBeforeBinding() {
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", """
                {"variable.height":{"type":"bezier_chain","input":0.5,
                 "nodes":{"0":{"value":"2","slope":"0"},"1":{"value":"4","slope":"0"}}}}
                """));
    }

    @Test
    void olderChainsReachTheLastValueAtTheFirstInteriorKey() throws IOException {
        String curves = """
                {"variable.before":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":0,"slope":0},"1":{"value":4,"slope":0},"2":{"value":8,"slope":0}}},
                 "variable.key":{"type":"bezier_chain","input":1,
                  "nodes":{"0":{"value":0,"slope":0},"1":{"value":4,"slope":0},"2":{"value":8,"slope":0}}},
                 "variable.after":{"type":"bezier_chain","input":1.5,
                  "nodes":{"0":{"value":0,"slope":0},"1":{"value":4,"slope":0},"2":{"value":8,"slope":0}}}}
                """;
        assertEquals(Map.of("before", 2F, "key", 8F, "after", 8F), sample("1.20.79", curves));
        assertEquals(Map.of("before", 2F, "key", 4F, "after", 6F), sample("1.20.80", curves));
    }

    @Test
    void skipsUnknownCurveTypesWithoutHidingOtherOutputs() throws IOException {
        String curves = """
                {"variable.skipped":{"type":"Linear","nodes":[1,3],"input":0.5},
                 "variable.active":{"type":"linear","nodes":[1,3],"input":0.5}}
                """;
        assertEquals(Map.of("active", 2F), sample("1.10.0", curves));
        assertEquals(Map.of("active", 2F), sample("1.26.70", curves));
    }

    @Test
    void onlyTypedEffectsAssignZeroToEmptyLinearAndShortSplineCurves() throws IOException {
        String curves = """
                {"variable.still":{"type":"linear","nodes":[2],"input":0.5},
                 "variable.empty":{"type":"linear","nodes":[],"input":0.5},
                 "variable.short":{"type":"catmull_rom","nodes":[2,2,2],"input":0.5},
                 "variable.long":{"type":"bezier","nodes":[1,1,3,3,7],"input":0.5}}
                """;
        assertEquals(Map.of("still", 2F), sample("1.20.79", curves));
        assertEquals(Map.of("still", 2F, "empty", 0F, "short", 0F, "long", 2F), sample("1.20.80", curves));
    }

    @Test
    void oldEffectsLeaveIncompleteBezierChainsUnassigned() throws IOException {
        String curves = """
                {"variable.no_slopes":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":2},"1":{"value":4}}},
                 "variable.strings":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":"2","slope":"0"},"1":{"value":"4","slope":"0"}}},
                 "variable.valid":{"type":"bezier_chain","input":0.5,
                  "nodes":{"0":{"value":2,"slope":0},"1":{"value":4,"slope":0}}}}
                """;
        assertEquals(Map.of("valid", 3F), sample("1.10.0", curves));
    }

    @Test
    void passesVersionedInputsNodesAndRangesToTheHostCompiler() throws IOException {
        var document = JsonParser.parseString("""
                {"format_version":"1.20.80","particle_effect":{"description":{"identifier":"demo:curve"},
                 "components":{},"curves":{"variable.height":{"type":"linear",
                  "input":{"expression":"clock","version":2},
                  "nodes":[0,{"expression":"peak","version":1}],
                  "horizontal_range":{"expression":"duration","version":2}}}}}
                """).getAsJsonObject();
        var compiler = new ParticleCurves.Compiler<Map<String, Float>>() {
            public ParticleCurves.Input<Map<String, Float>> compile(String source, float fallback) {
                return values -> values.getOrDefault(source, fallback);
            }

            @Override
            public ParticleCurves.Input<Map<String, Float>> compileScript(Expression.Script script, float fallback) {
                return compile(script.source() + script.version(), fallback);
            }
        };
        var bound = ParticleDefinition.read(document).parsedCurves().compile(compiler,
                name -> (values, result) -> values.put(name, result));
        var state = new HashMap<>(Map.of("clock2", .5F, "peak1", 8F, "duration2", 2F));
        bound.apply(state);
        assertEquals(2F, state.get("height"));
    }

    @Test
    void negativeChainKeysOnlyContributeToTypedEffects() throws IOException {
        String curves = """
                {"variable.height":{"type":"bezier_chain","input":0,
                  "nodes":{"-1":{"value":0,"slope":0},"0":{"value":4,"slope":0},"1":{"value":8,"slope":0}}}}
                """;
        assertTrue(sample("1.20.79", curves).isEmpty());
        assertEquals(Map.of("height", 4F), sample("1.20.80", curves));
    }

    @Test
    void onlyLegacyCurvesAcceptBooleanInputs() throws IOException {
        String curves = """
                {"variable.enabled":{"type":"linear","input":true,"nodes":[0,4]}}
                """;
        assertEquals(Map.of("enabled", 4F), sample("1.20.79", curves));
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", curves));
    }

    @Test
    void onlyLegacyCurvesAcceptBooleanNodes() throws IOException {
        String curves = """
                {"variable.height":{"type":"linear","input":1,"nodes":[0,true]}}
                """;
        assertEquals(Map.of("height", 1F), sample("1.20.79", curves));
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", curves));
    }

    @Test
    void olderCurveExpressionsFallBackForScriptObjects() throws IOException {
        String curves = """
                {"variable.range":{"type":"linear","input":0.25,"nodes":[0,4],
                  "horizontal_range":{"expression":"0.5","version":2}}}
                """;
        assertEquals(Map.of("range", 1F), sample("1.20.79", curves));
    }

    @Test
    void olderChainsKeepSideOnlyAndSplitValueKeys() throws IOException {
        var values = sample("1.10.0", """
                {"variable.split":{"type":"bezier_chain","input":0,
                  "nodes":{"0":{"value":3,"right_value":5},"1":{"value":1,"slope":0}}},
                 "variable.outgoing":{"type":"bezier_chain","input":0,
                  "nodes":{"0":{"right_value":4,"slope":0},"1":{"value":1,"slope":0}}},
                 "variable.incoming":{"type":"bezier_chain","input":0,
                  "nodes":{"0":{"left_value":4,"slope":0},"1":{"value":1,"slope":0}}}}
                """);
        assertEquals(Map.of("split", 5F, "outgoing", 4F, "incoming", 0F), values);
    }

    @Test
    void onlyLegacyEffectsDefaultMissingInputsAndSkipUntypedCurves() throws IOException {
        String noInput = """
                {"variable.height":{"type":"linear","nodes":[2,4]}}
                """;
        String noType = """
                {"variable.height":{"input":0.5,"nodes":[2,4]}}
                """;
        assertEquals(Map.of("height", 2F), sample("1.20.79", noInput));
        assertTrue(sample("1.20.79", noType).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", noInput));
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", noType));
    }

    @Test
    void unknownBezierFieldsDropOldCurvesAndFailTypedDecoding() throws IOException {
        String curves = """
                {"variable.height":{"type":"bezier_chain","input":0,
                  "nodes":{"0":{"value":3,"slope":0,"extra":2},"1":{"value":4,"slope":0}}}}
                """;
        assertTrue(sample("1.20.79", curves).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", curves));
    }

    @Test
    void olderChainsRequireUnsignedDecimalTimeKeys() throws IOException {
        String curves = """
                {"variable.signed":{"type":"bezier_chain","input":0,
                  "nodes":{"-0":{"value":3,"slope":0},"1":{"value":4,"slope":0}}},
                 "variable.exponent":{"type":"bezier_chain","input":0,
                  "nodes":{"1e-4":{"value":3,"slope":0},"1":{"value":4,"slope":0}}}}
                """;
        assertTrue(sample("1.20.79", curves).isEmpty());
        assertEquals(Map.of("signed", 3F, "exponent", 3F), sample("1.20.80", curves));
    }

    @Test
    void badLegacyTimesLeaveOtherCurvesAvailable() throws IOException {
        var values = sample("1.20.79", """
                {"variable.dot":{"type":"bezier_chain","input":0,
                  "nodes":{".":{"value":3,"slope":0},"1":{"value":4,"slope":0}}},
                 "variable.invalid":{"type":"bezier_chain","input":0,
                  "nodes":{"1.2.3":{"value":3,"slope":0},"2":{"value":4,"slope":0}}},
                 "variable.huge":{"type":"bezier_chain","input":0,
                  "nodes":{"1234567890123456789012345678901234567890":{"value":3,"slope":0},"1":{"value":4,"slope":0}}},
                 "variable.valid":{"type":"bezier_chain","input":0.5,
                  "nodes":{".5":{"value":3,"slope":0},"1":{"value":4,"slope":0}}}}
                """);
        assertEquals(Map.of("valid", 3F), values);
    }

    @Test
    void missingAndMisshapenLegacyNodesDoNotDiscardTheOtherCurves() throws IOException {
        String curves = """
                {"variable.missing":{"type":"linear","input":1},
                 "variable.object":{"type":"linear","input":1,"nodes":{}},
                 "variable.array":{"type":"bezier_chain","input":1,"nodes":[]},
                 "variable.scalar":{"type":"bezier_chain","input":1,
                  "nodes":{"0":3,"1":{"value":1,"slope":0}}},
                 "variable.valid":{"type":"linear","input":1,"nodes":[0,3]}}
                """;
        assertEquals(Map.of("valid", 3F), sample("1.20.79", curves));
        assertThrows(IllegalArgumentException.class, () -> sample("1.20.80", curves));
    }

    @Test
    void emptyTypedChainsAlsoAcceptAnEmptyArray() throws IOException {
        var values = sample("1.20.80", """
                {"variable.empty":{"type":"bezier_chain","input":0,"nodes":[]},
                 "variable.active":{"type":"linear","input":1,"nodes":[0,3]}}
                """);
        assertEquals(Map.of("active", 3F), values);
    }

    private static Map<String, Float> sample(String version, String curves) throws IOException {
        var document = JsonParser.parseString("""
                {"format_version":"%s","particle_effect":{"description":{"identifier":"demo:curve"},
                 "components":{},"curves":%s}}
                """.formatted(version, curves)).getAsJsonObject();
        var effect = ParticleDefinition.read(document);
        var bound = effect.parsedCurves().<Map<String, Float>>compile((source, fallback) -> fail(),
                name -> (variables, value) -> variables.put(name, value));
        var values = new HashMap<String, Float>();
        bound.apply(values);
        return values;
    }
}
