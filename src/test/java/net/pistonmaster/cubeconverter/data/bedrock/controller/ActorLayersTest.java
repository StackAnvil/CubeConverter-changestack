package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockEntityData;
import net.pistonmaster.cubeconverter.model.GeometryQueries;
import net.pistonmaster.cubeconverter.parser.bedrock.controller.BedrockControllerParser;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class ActorLayersTest {
    @Test void skipsInactiveLayersAndPreservesOrderedVisibilityAndPartialTint() {
        var controller = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.a":{"geometry":"geometry.a","textures":["texture.a"],
             "part_visibility":[{"*":false},{"head*":true}],"overlay_color":{"r":"0.5"}}}}
            """).get(0);
        var entity = BedrockEntityData.builder("a").controllers(List.of(new BedrockActorData.RenderController("a","0"),
                new BedrockActorData.RenderController("a","1"))).build();
        var layers = RenderEvaluation.layers(entity, Map.of("a", controller), s -> s, arrays -> {},
                s -> switch (s) { case "true" -> 1f; case "false" -> 0f; default -> Float.parseFloat(s); });
        assertEquals(1, layers.size());
        var layer = layers.get(0);
        assertFalse(layer.visible("leg", true));
        assertTrue(layer.visible("head2", false));
        var tint = layer.colors().values().iterator().next();
        assertEquals(0.5f, tint.red());
        assertNull(tint.alpha());
    }

    @Test void delayedTexturesUseEachDrawsOwnArraysAndShareOneAnimationSample() {
        var controllers = BedrockControllerParser.parse("""
                {"render_controllers":{
                  "controller.render.coat":{"geometry":"geometry.coat","textures":["Array.skin[0]"],
                    "arrays":{"textures":{"Array.skin":["Texture.fur"]}}},
                  "controller.render.body":{"geometry":"geometry.body","textures":["Array.skin[0]"],
                    "arrays":{"textures":{"Array.skin":["Texture.wool"]}}}}}
                """);
        var entity = BedrockEntityData.builder("sheep").controllers(List.of(
                new BedrockActorData.RenderController("coat", "1"),
                new BedrockActorData.RenderController("body", "1"))).build();
        var arrays = new HashMap<String, String[]>();
        int[] samples = {0};
        var layers = RenderEvaluation.layers(entity, Map.of("coat", controllers.get(0), "body", controllers.get(1)),
                source -> {
                    if (source.equals("Array.skin[0]")) {
                        assertEquals(1, samples[0]);
                        return arrays.get("skin")[0];
                    }
                    if (source.startsWith("geometry.")) assertEquals(0, samples[0]);
                    return source;
                }, values -> {
                    arrays.clear();
                    arrays.putAll(values);
                }, Float::parseFloat, id -> RenderBoneOrder.of(List.of()), RenderEvaluation.DEFERRED, () -> samples[0]++);
        assertEquals(1, samples[0]);
        assertEquals(List.of("Texture.fur"), layers.get(0).surface().textures());
        assertEquals(List.of("Texture.wool"), layers.get(1).surface().textures());
    }

    @Test void lightingUvsAndTintsSeeTheCurrentPassTextureArrays() {
        var controllers = BedrockControllerParser.parse("""
                {"render_controllers":{
                  "controller.render.coat":{"geometry":"Geometry.body","textures":["Texture.first"],
                    "arrays":{"textures":{"Array.value":["Texture.coat"]}},
                    "light_color_multiplier":"Array.value[0]","uv_anim":{"offset":["Array.value[0]",0]},
                    "overlay_color":{"r":"Array.value[0]"}},
                  "controller.render.body":{"geometry":"Geometry.body","textures":["Texture.second"],
                    "arrays":{"textures":{"Array.value":["Texture.body"]}},
                    "light_color_multiplier":"Array.value[0]","uv_anim":{"offset":["Array.value[0]",0]},
                    "overlay_color":{"r":"Array.value[0]"}}}}
                """);
        var entity = BedrockEntityData.builder("sheep").controllers(List.of(
                new BedrockActorData.RenderController("coat", "1"),
                new BedrockActorData.RenderController("body", "1"))).build();
        var arrays = new HashMap<String, String[]>();
        for (boolean deferred : List.of(false, true)) {
            var layers = RenderEvaluation.layers(entity, Map.of("coat", controllers.get(0), "body", controllers.get(1)),
                    source -> switch (source) {
                        case "Texture.coat" -> "0.5";
                        case "Texture.body" -> "0.75";
                        default -> source;
                    }, values -> {
                        arrays.clear();
                        arrays.putAll(values);
                    }, source -> Float.parseFloat(source.equals("Array.value[0]") ? arrays.get("value")[0] : source),
                    null, new RenderEvaluation.Timing(deferred, Set.of(), Map.of()), () -> {});
            for (int i = 0; i < 2; i++) {
                float expected = i == 0 ? .5F : .75F;
                assertEquals(expected, layers.get(i).surface().light());
                assertEquals(expected, layers.get(i).surface().offsetU());
                assertEquals(expected, layers.get(i).colors().get("overlay_color").red());
            }
        }
    }

    @Test void appliesCaseInsensitiveBonePatternsInDeclarationOrder() {
        var controller = BedrockControllerParser.parse("""
            {"render_controllers":{"controller.render.a":{"geometry":"geometry.a","textures":["texture.a"],
             "part_visibility":[{"*":false},{"B*":true},{"BODY_tip":false},{"ARM":true}]}}}
            """).get(0);
        var entity = BedrockEntityData.builder("a").controllers(List.of(new BedrockActorData.RenderController("a","1"))).build();
        var layer = RenderEvaluation.layers(entity, Map.of("a", controller), source -> source, arrays -> {},
                source -> switch (source) { case "true" -> 1f; case "false" -> 0f; default -> Float.parseFloat(source); }).get(0);
        assertTrue(layer.visible("body", false));
        assertFalse(layer.visible("body_Tip", true));
        assertTrue(layer.visible("arm", false));
        assertFalse(layer.visible("leg", true));
    }

    @Test void acceptsNamedAxesAndTruncatesNumericAxes() {
        var offsets = Map.of("tip", new GeometryQueries.Pivot(2, 4, 6));
        assertEquals(6, GeometryQueries.pivot(offsets, List.of("tip","z")));
        assertEquals(4, GeometryQueries.pivot(offsets, List.of("tip",1.9)));
        assertEquals(0, GeometryQueries.pivot(offsets, List.of("tip",3)));
    }

    @Test void callbackLayersFinishOneDrawBeforeTestingTheNext() {
        var controllers = BedrockControllerParser.parse("""
                {"render_controllers":{
                  "controller.render.body":{"geometry":"Geometry.body","textures":["Texture.wool"],
                    "materials":[{"*":"Material.ready"}],"part_visibility":[{"head":"ready"}]},
                  "controller.render.coat":{"geometry":"Geometry.coat","textures":["Texture.fur"]}}}
                """);
        var entity = BedrockEntityData.builder("sheep").controllers(List.of(
                new BedrockActorData.RenderController("body", "1"),
                new BedrockActorData.RenderController("coat", "ready"))).build();
        var variables = new HashMap<String, Float>();
        var layers = RenderEvaluation.layers(entity, Map.of("body", controllers.get(0), "coat", controllers.get(1)),
                source -> {
                    if (source.equals("Material.ready")) variables.put("ready", 1F);
                    return source;
                }, arrays -> {}, source -> source.equals("ready") ? variables.getOrDefault(source, 0F) : Float.parseFloat(source));
        assertEquals(2, layers.size());
        assertTrue(layers.get(0).visible("head", false));
        assertEquals(List.of("Texture.fur"), layers.get(1).surface().textures());
    }
}
