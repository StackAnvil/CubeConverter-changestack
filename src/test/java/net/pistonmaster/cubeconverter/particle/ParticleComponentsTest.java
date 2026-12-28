package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.Expression;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParticleComponentsTest {
    private static JsonObject json(String value) {
        return JsonParser.parseString(value).getAsJsonObject();
    }

    private static ParticleBillboard billboard(String version, String settings) {
        var document = json("""
                {"format_version":"%s","particle_effect":{"description":{"identifier":"demo:smoke"},
                  "components":{"minecraft:particle_appearance_billboard":%s}}}
                """.formatted(version, settings));
        return ParticleDefinition.DECODER.decode(document).parsedComponents().billboard();
    }

    @Test void legacyBillboardsIgnoreMisspelledDimensionsAndRetainTheCanonicalOnes() {
        String settings = """
                {"size":[1,1],"uv":{"texturewidth":8,"textureheight":16,"texture_height":4}}
                """;
        var legacy = billboard("1.20.79", settings);
        assertEquals(1, legacy.width());
        assertEquals(4, legacy.height());
        assertTrue(legacy.diagnostics().stream().anyMatch(text -> text.contains("texture_width")));
        assertTrue(legacy.diagnostics().stream().anyMatch(text -> text.contains("texture_height")));
        assertThrows(IllegalArgumentException.class, () -> billboard("1.20.80", settings));
    }

    @Test void legacyBillboardsRecoverTheRemainingUvFieldsWhenOneIsMalformed() {
        for (String value : List.of("[]", "null")) {
            String settings = "{\"size\":[1,1],\"uv\":" + value + "}";
            var defaults = billboard("1.10.0", settings);
            assertNull(defaults.uv());
            assertEquals(1, defaults.width());
            assertThrows(IllegalArgumentException.class, () -> billboard("1.26.70", settings));
        }
        String settings = """
                {"size":[1,1],"uv":{"uv":[3],"uv_size":[4,8],"texture_width":16}}
                """;
        var legacy = billboard("1.10.0", settings);
        assertNull(legacy.uv());
        assertEquals(List.of(new Expression.Constant(4), new Expression.Constant(8)), legacy.uvSize());
        assertEquals(16, legacy.width());
        assertThrows(IllegalArgumentException.class, () -> billboard("1.26.70", settings));
    }

    @Test void typedBillboardsPreserveSignedDimensionsAndRejectFractionalOnes() {
        String settings = """
                {"size":[1,1],"uv":{"texture_width":-16,"texture_height":0}}
                """;
        var legacy = billboard("1.20.79", settings);
        var typed = billboard("1.20.80", settings);
        assertEquals(1, legacy.width());
        assertEquals(1, legacy.height());
        assertEquals(-16, typed.width());
        assertEquals(0, typed.height());
        assertThrows(IllegalArgumentException.class, () -> billboard("1.26.70", """
                {"size":[1,1],"uv":{"texture_width":2.5}}
                """));
    }

    @Test void typedCustomDirectionsWithoutVectorsKeepTheirUvs() {
        String settings = """
                {"size":[1,1],"direction":{"mode":"custom"},"uv":{"texture_width":16,"uv":[2,1]}}
                """;
        var legacy = billboard("1.20.79", settings);
        assertFalse(legacy.direction().readUv());
        assertNull(legacy.uv());
        var typed = billboard("1.20.80", settings);
        assertTrue(typed.direction().readUv());
        assertEquals(16, typed.width());
        assertEquals(List.of(new Expression.Constant(2), new Expression.Constant(1)), typed.uv());
    }

    @Test void typedDirectionsRejectInvalidModesAndVectorsEvenWhenTheVectorIsInactive() {
        for (String direction : List.of("{}", "null", """
                {"mode":"custom_direction","custom_direction":[0,1,0]}
                """, """
                {"mode":"derive_from_velocity","custom_direction":[0,1]}
                """, """
                {"mode":"custom","custom_direction":[1,true,1]}
                """, """
                {"mode":"derive_from_velocity","min_speed_threshold":"1"}
                """)) {
            String settings = "{\"size\":[1,1],\"direction\":" + direction + "}";
            assertThrows(IllegalArgumentException.class, () -> billboard("1.26.70", settings), direction);
        }
    }

    @Test void typedFlipbooksRequireABaseAndFrameCountButAllowDefaultSizeAndStep() {
        String settings = """
                {"size":[1,1],"uv":{"flipbook":{"base_UV":[2,1],"max_frame":"v.frames"}}}
                """;
        var animation = billboard("1.20.80", settings).flipbook();
        assertEquals("v.frames", animation.maxFrame().script());
        assertEquals(List.of(1F, 1F), animation.size());
        assertEquals(List.of(0F, 0F), animation.step());
        for (String data : List.of("{\"base_UV\":[1,1]}", "{\"max_frame\":1}",
                "{\"base_UV\":[1,1],\"max_frame\":1,\"loop\":1}",
                "{\"base_UV\":[1,1],\"max_frame\":1,\"size_UV\":[1]}")) {
            String raw = "{\"size\":[1,1],\"uv\":{\"flipbook\":" + data + "}}";
            assertNotNull(billboard("1.10.0", raw).flipbook());
            assertThrows(IllegalArgumentException.class, () -> billboard("1.20.80", raw), data);
        }
    }

    @Test void typedDirectionEnumsAcceptMixedCaseAndPreserveScriptVersions() {
        var direction = billboard("1.20.80", """
                {"size":[1,1],"direction":{"mode":"CuStOm",
                 "custom_direction":[0,{"expression":"v.axis","version":2},1]}}
                """).direction();
        assertTrue(direction.custom());
        assertEquals(new ParticleBillboard.Operand(0, "v.axis", 2), direction.vector().get(1));
    }

    @Test void malformedLegacySizeAndFacingStillAllowTheBillboardToRender() {
        String settings = """
                {"size":[1],"facing_camera_mode":{},"uv":{"texture_width":8}}
                """;
        var legacy = billboard("1.20.79", settings);
        assertNull(legacy.size());
        assertNull(legacy.facing());
        assertEquals(8, legacy.width());
        assertThrows(IllegalArgumentException.class, () -> billboard("1.20.80", settings));
    }

    @Test void onlyTypedEffectsUseVersionedFlipbookOperands() {
        String settings = """
                {"size":[1,1],"uv":{"flipbook":{
                 "base_UV":[{"expression":"10","version":1},2],"max_frame":2}}}
                """;
        var legacy = billboard("1.20.79", settings).flipbook();
        assertEquals(List.of(new ParticleBillboard.Operand(0, null), new ParticleBillboard.Operand(2, null)), legacy.base());
        var typed = billboard("1.20.80", settings).flipbook();
        assertEquals(new ParticleBillboard.Operand(0, "10", 1), typed.base().get(0));
    }

    @Test void typedEffectsValidateStaticUvsBeforeChoosingTheFlipbook() {
        String settings = """
                {"size":[1,1],"uv":{"uv":[0],"flipbook":{"base_UV":[10,1],"max_frame":2}}}
                """;
        var legacy = billboard("1.20.79", settings);
        assertNull(legacy.uv());
        assertEquals(10, legacy.flipbook().base().get(0).number());
        assertThrows(IllegalArgumentException.class, () -> billboard("1.20.80", settings));
    }

    @Test void invalidFlipbooksStillMaskOrdinaryUvsAndOnlyActiveDirectionsAreDecoded() {
        var billboard = ParticleBillboard.DECODER.decode(json("""
                {"direction":{"mode":"custom","custom_direction":[2,{},true]},
                 "uv":{"flipbook":[],"uv":"ignored","uv_size":[1]}}
                """));
        assertNull(billboard.flipbook());
        assertNull(billboard.uv());
        assertEquals(List.of(2F, 0F, 1F), billboard.direction().vector().stream()
                .map(ParticleBillboard.Operand::number).toList());
        assertEquals(1, billboard.direction().diagnostics().size());
        var absent = ParticleBillboard.DECODER.decode(json("{}"));
        var explicit = ParticleBillboard.DECODER.decode(json("{\"direction\":null}"));
        assertEquals(.01F, absent.direction().thresholdSquared());
        assertEquals(0F, explicit.direction().thresholdSquared());
    }

    @Test void authoredExpressionsSurviveParsingWithoutAWorldOrEvaluator() {
        var emitter = new ParticleComponents(json("""
                {"minecraft:emitter_shape_disc":{"direction":"inwards","radius":"v.size","plane_normal":"z"},
                 "minecraft:emitter_local_space":{"position":true},
                 "minecraft:particle_lifetime_expression":{"max_lifetime":"v.life"},
                 "minecraft:emitter_lifetime_looping":{"active_time":"v.active","sleep_time":2}}
                """));
        assertEquals(ParticleComponents.Direction.INWARDS, emitter.shape().direction());
        assertEquals(new Expression.Script("v.size"), emitter.shape().radius());
        assertEquals(new Expression.Script("v.active"), emitter.emitterLifetime().activeTime());
        assertEquals(new Expression.Script("v.life"), emitter.particleLifetime().maximum());
        assertTrue(emitter.localSpace().position());
        assertFalse(emitter.localSpace().velocity());
        var billboard = ParticleBillboard.DECODER.decode(json("""
                {"uv":{"texture_width":32,"flipbook":{"base_UV":[0,0],"step_UV":[4,0],"max_frame":"v.frames"}}}
                """));
        var flipbook = billboard.flipbook();
        assertEquals("v.frames", flipbook.maxFrame().script());
        var tint = ParticleComponents.Tint.read(json("""
                {"gradient":{"1":"#ffffff","0.2":"#ff0000"},"interpolant":"v.age"}
                """));
        assertEquals(new Expression.Constant(1), tint.stops().get(0).color().get(0));
    }

    @Test void eventBudgetsSpanAllRootsAndWeightedChoicesPreserveSequences() {
        var document = json("""
                {"spawn":{"randomize":[{"weight":0,"log":"skip"},{"weight":2,
                    "sequence":[{"expression":"v.x=1;"},{"sound_effect":{"event_name":"pop"}}]}]},"done":{}}
                """);
        var event = ParticleEvents.read(document, 2, 6).get("spawn").choose(0);
        assertEquals("pop", event.sequence().get(1).sound());
        assertThrows(IllegalArgumentException.class, () -> ParticleEvents.read(document, 2, 5));
        assertThrows(IllegalArgumentException.class, () -> ParticleEvents.read(document, 1, 6));
        var lifetime = ParticleEvents.lifetime(json("""
                {"creation_event":"spawn","timeline":{"10":"done","2":["a","b"]}}
                """));
        assertEquals(List.of("a", "b"), lifetime.timeline().get(0).names());
    }

    @Test void equalTimesRetainTheirAuthoredKeysAndOrder() {
        var events = ParticleEvents.lifetime(JsonParser.parseString("""
                {"timeline":{"1":"first","0":"start","1.0":["second"]}}
                """).getAsJsonObject());
        assertEquals(List.of("0", "1", "1.0"), events.timeline().stream().map(ParticleEvents.Timed::key).toList());
        assertEquals(List.of("second"), events.timeline().get(2).names());
    }

    @Test void keepsEmitterEventsSeparateFromParticleEvents() {
        var components = new ParticleComponents(json("""
                {"minecraft:emitter_lifetime_events":{"creation_event":["start","pulse"],"expiration_event":"end",
                    "timeline":{"10":"last","2":["early","next"],"2.0":"duplicate"}},
                 "minecraft:particle_lifetime_events":{"creation_event":"spawn","expiration_event":["fade","smoke"]}}
                """));
        var emitter = components.emitterEvents().lifetime();
        assertEquals(List.of("start", "pulse"), emitter.creation());
        assertEquals(List.of("end"), emitter.expiration());
        assertEquals(List.of(new ParticleEvents.Timed("2", 2, List.of("early", "next")),
                new ParticleEvents.Timed("10", 10, List.of("last"))), emitter.timeline());
        assertEquals(List.of("spawn"), components.particleEvents().creation());
        assertEquals(List.of("fade", "smoke"), components.particleEvents().expiration());
    }

    @Test void fixedDistancesExcludeTheUpperBoundaryAndIntervalsIncludeIt() {
        var emitter = new ParticleComponents(json("""
                {"minecraft:emitter_lifetime_events":{
                  "travel_distance_events":{"2":"at_two","1.5":["first","second"],"0":"start"},
                  "looping_travel_distance_events":[{"distance":0.25,"effects":["pulse","spark"]},
                                                     {"distance":2,"effects":"repeat"}]}}
                """)).emitterEvents();
        var fired = new ArrayList<String>();
        emitter.travel(0, 2, false, fired::addAll);
        assertEquals(List.of("start", "first", "second", "pulse", "spark", "repeat"), fired);
        fired.clear();
        emitter.travel(2, 2, false, fired::addAll);
        emitter.travel(2, 2.1F, false, fired::addAll);
        emitter.travel(2.1F, 5, true, fired::addAll);
        assertEquals(List.of("at_two"), fired);
    }

    @Test void travelKeysUseNumericPrefixesAndTheFirstSpellingForEqualDistances() {
        var emitter = new ParticleComponents(json("""
                {"minecraft:emitter_lifetime_events":{"travel_distance_events":{
                  "10":"last","2.00":"duplicate","2":"second","1.2e-1blocks":"early","invalid":"start"}}}
                """)).emitterEvents();
        var fired = new ArrayList<String>();
        emitter.travel(0, 11, false, fired::addAll);
        assertEquals(List.of("start", "early", "second", "last"), fired);
    }

    @Test void invalidEmitterTriggersReportTheComponentAndEntry() {
        var malformed = new ParticleComponents(json("""
                {"minecraft:emitter_lifetime_events":{"looping_travel_distance_events":[
                  {"distance":1,"effects":"one"},{"distance":"two","effects":"two"}]}}
                """));
        var error = assertThrows(IllegalArgumentException.class, malformed::emitterEvents);
        assertTrue(error.getMessage().contains("minecraft:emitter_lifetime_events.looping_travel_distance_events[1].distance"));
        assertThrows(IllegalArgumentException.class, () -> new ParticleComponents(json("""
                {"minecraft:emitter_lifetime_events":{"travel_distance_events":{"NaN":"invalid"}}}
                """)).emitterEvents());
    }

    @Test void durationAndExpressionCoexistButTwoDurationsConflict() {
        var data = JsonParser.parseString("""
                {"minecraft:emitter_lifetime_once":{"active_time":3},
                 "minecraft:emitter_lifetime_expression":{"activation_expression":"q.active"}}
                """).getAsJsonObject();
        var components = new ParticleComponents(data);
        assertEquals(ParticleComponents.Duration.ONCE, components.emitterLifetime().kind());
        assertTrue(components.emitterLifetime().hasExpression());
        data.add("minecraft:emitter_lifetime_looping", new JsonObject());
        var failure = assertThrows(IllegalArgumentException.class, components::emitterLifetime);
        assertTrue(failure.getMessage().contains("emitter_lifetime_looping"));
        assertTrue(failure.getMessage().contains("emitter_lifetime_once"));
    }

    @Test void emptyGroupsSuppressMalformedLeafActionsAndValidLeavesRetainScripts() {
        var events = ParticleEvents.read(json("""
                {"group":{"sequence":[],"particle_effect":false},"child":{"log":"start",
                "particle_effect":{"effect":"test:spark","type":"emitter","pre_effect_expression":"v.x=1;"},
                "sound_effect":{"event_name":"pop"},"expression":"v.y=2;"}}
                """));
        assertTrue(events.get("group").composite());
        var leaf = events.get("child").leaf();
        assertEquals("v.x=1;", leaf.spawn().initialization().getAsString());
        assertEquals("v.y=2;", leaf.expression().getAsString());
        assertEquals("pop", leaf.sound());
        assertEquals("start", leaf.log());
    }

    @Test void hexParticleTintsUseTheAuthoredHighByteWhileRgbArraysDefaultToOpaque() {
        var tint = ParticleComponents.Tint.read(json("""
                {"gradient":["#4080c0","#ff4080c0",[0.25,0.5,0.75],"#804080c0"],"interpolant":"v.age"}
                """));
        var shortHex = tint.stops().get(0).color();
        assertEquals(tint.stops().get(1).color().subList(0, 3), shortHex.subList(0, 3));
        assertEquals(new Expression.Constant(0), shortHex.get(3));
        assertEquals(new Expression.Constant(1), tint.stops().get(1).color().get(3));
        assertEquals(new Expression.Constant(1), tint.stops().get(2).color().get(3));
        assertEquals(new Expression.Constant(128 / 255F), tint.stops().get(3).color().get(3));
    }
}
