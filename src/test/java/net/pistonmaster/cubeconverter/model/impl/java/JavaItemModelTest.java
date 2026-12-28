package net.pistonmaster.cubeconverter.model.impl.java;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JavaItemModelTest {

    @Test
    void displayScalingComposesWithEditedJavaTransformsAndLeavesTheSourceIntact() {
        var input = JsonParser.parseString("""
                {"display":{"fixed":{"scale":[-2,0,0.125],"rotation":[0,45,0],"translation":[1,2,-3]},
                            "gui":{"scale":[1.123456789,2,1]},"custom":{"scale":[1,2,3]}}}
                """).getAsJsonObject();
        var model = JavaItemModel.fromJson(input);
        var original = input.getAsJsonObject("display");
        var identity = model.toJsonWithDisplayScale().getAsJsonObject("display");
        assertEquals(original.get("gui").toString(), identity.get("gui").toString());
        model.scale(2);
        var display = model.toJsonWithDisplayScale().getAsJsonObject("display");
        var fixed = display.getAsJsonObject("fixed");
        assertEquals(JsonParser.parseString("[-4,0,0.25]"), fixed.get("scale"));
        assertEquals(JsonParser.parseString("[2,2,2]"), display.getAsJsonObject("head").get("scale"));
        assertEquals(original.getAsJsonObject("fixed").get("rotation"), fixed.get("rotation"));
        assertEquals(original.getAsJsonObject("fixed").get("translation"), fixed.get("translation"));
        assertEquals(original.get("custom"), display.get("custom"));
        assertEquals(original, model.toJson().get("display"));
        assertEquals(display, model.toJsonWithDisplayScale().get("display"));
    }

    @Test
    void fittedGuiAlreadyAccountsForShrinkingAnOversizedModel() {
        var source = BedrockGeometryParser.parse("""
                {"format_version":"1.21.20","minecraft:geometry":[{
                 "description":{"identifier":"geometry.wide","texture_width":128,"texture_height":128},
                 "bones":[{"name":"root","cubes":[{"origin":[-48,0,-8],"size":[96,16,16],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"fit_to_frame":true,"rotation":[0,0,0],"scale":[1,1,1]},
                    "ground":{"scale":[1,0.5,1.5]}}}]}
                """).get(0);
        var item = source.toJavaItemModel("base", ItemExportOptions.MODERN);
        assertTrue(item.scale() > 1);
        var output = item.toJsonWithDisplayScale();
        var element = output.getAsJsonArray("elements").get(0).getAsJsonObject();
        float width = element.getAsJsonArray("to").get(0).getAsFloat() - element.getAsJsonArray("from").get(0).getAsFloat();
        float height = element.getAsJsonArray("to").get(1).getAsFloat() - element.getAsJsonArray("from").get(1).getAsFloat();
        var display = output.getAsJsonObject("display");
        assertEquals(16, width * display.getAsJsonObject("gui").getAsJsonArray("scale").get(0).getAsFloat(), 0.0001);
        assertEquals(8, height * display.getAsJsonObject("ground").getAsJsonArray("scale").get(1).getAsFloat(), 0.0001);
        assertEquals(96, width * display.getAsJsonObject("fixed").getAsJsonArray("scale").get(0).getAsFloat(), 0.0001);

        item.display().add("gui", item.display().get("gui").deepCopy());
        assertEquals(output, item.toJsonWithDisplayScale());

        var gui = item.display().getAsJsonObject("gui");
        gui.add("translation", JsonParser.parseString("[1,0,0]"));
        var moved = item.toJsonWithDisplayScale().getAsJsonObject("display").getAsJsonObject("gui");
        assertEquals(16, width * moved.getAsJsonArray("scale").get(0).getAsFloat(), 0.0001);
        assertEquals(gui.get("translation"), moved.get("translation"));

        gui.add("rotation", JsonParser.parseString("[0,0,90]"));
        float fitted = item.scale();
        item.scale(fitted / 2);
        var smaller = item.toJsonWithDisplayScale().getAsJsonObject("display").getAsJsonObject("gui");
        assertEquals(8, width * smaller.getAsJsonArray("scale").get(0).getAsFloat(), 0.0001);
        assertEquals(gui.get("translation"), smaller.get("translation"));
        assertEquals(gui.get("rotation"), smaller.get("rotation"));
        item.scale(fitted);
        item.display().add("gui", JsonParser.parseString("{\"scale\":[0.5,1,1]}"));
        var edited = item.toJsonWithDisplayScale().getAsJsonObject("display").getAsJsonObject("gui");
        assertEquals(48, width * edited.getAsJsonArray("scale").get(0).getAsFloat(), 0.0001);
    }

    @Test
    void manualScaleAlsoAppliesToGuiFramingOnAnUnshrunkModel() {
        var source = BedrockGeometryParser.parse("""
                {"format_version":"1.21.20","minecraft:geometry":[{
                 "description":{"identifier":"geometry.small","texture_width":32,"texture_height":32},
                 "bones":[{"name":"root","cubes":[{"origin":[-4,4,-4],"size":[8,8,8],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"rotation":[0,0,0],"scale":[1,1,1]}}}]}
                """).get(0);
        var item = source.toJavaItemModel("base", ItemExportOptions.MODERN);
        assertEquals(1, item.scale());
        item.scale(0.5F);
        var gui = item.toJsonWithDisplayScale().getAsJsonObject("display").getAsJsonObject("gui");
        assertEquals(JsonParser.parseString("[1,1,1]"), gui.get("scale"));
        assertEquals(JsonParser.parseString("[2,2,2]"), item.display().getAsJsonObject("gui").get("scale"));
    }

    @Test
    void displayScalingRestoresTheBedrockOriginBeforeApplyingRotation() {
        var source = BedrockGeometryParser.parse("""
                {"format_version":"1.21.20","minecraft:geometry":[{
                 "description":{"identifier":"geometry.wide","texture_width":128,"texture_height":128},
                 "bones":[{"name":"root","cubes":[{"origin":[-48,0,-8],"size":[96,16,16],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"fit_to_frame":false,"rotation":[0,0,0],"scale":[0.125,0.5,1]},
                    "head":{"rotation":[0,0,90],"scale":[1,0.5,1],"translation":[2,3,4]}}}]}
                """).get(0);
        var item = source.toJavaItemModel("base", ItemExportOptions.MODERN);
        var output = item.toJsonWithDisplayScale();
        var element = output.getAsJsonArray("elements").get(0).getAsJsonObject();
        float center = (element.getAsJsonArray("to").get(1).getAsFloat() + element.getAsJsonArray("from").get(1).getAsFloat()) / 2;
        var gui = output.getAsJsonObject("display").getAsJsonObject("gui");
        float offset = gui.getAsJsonArray("translation").get(1).getAsFloat();
        assertEquals(0, (center - 8) * gui.getAsJsonArray("scale").get(1).getAsFloat() + offset, 0.0001);
        var translation = output.getAsJsonObject("display").getAsJsonObject("head").getAsJsonArray("translation");
        assertEquals(-2, translation.get(0).getAsFloat(), 0.0001);
        assertEquals(3, translation.get(1).getAsFloat(), 0.0001);
        assertEquals(4, translation.get(2).getAsFloat(), 0.0001);
    }

    @Test
    void movesBothCornersEquallyForPositiveAndNegativeInflation() {
        for (float amount : new float[]{0.5F, -0.5F}) {
            final var model = geometry("""
                    {"origin":[-4,2,-4],"size":[8,8,8],"inflate":%s,"uv":[0,0]}
                    """.formatted(amount)).toJavaItemModel("test", ItemExportOptions.MODERN);
            final var element = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
            for (int axis = 0; axis < 3; axis++) {
                final float start = axis == 1 ? 2 : 4;
                assertEquals(start - amount, element.getAsJsonArray("from").get(axis).getAsFloat());
                assertEquals(start + 8 + amount, element.getAsJsonArray("to").get(axis).getAsFloat());
            }
        }
    }

    @Test
    void exportsReinsertedCubeLast() {
        final var geometry = geometry("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":{"north":{"uv":[0,0]}}},
            {"origin":[2,0,0],"size":[2,2,2],"uv":{"south":{"uv":[0,0]}}}
            """);
        final var cubes = geometry.bones().get(0).getCubes();
        final var first = cubes.remove(0);
        cubes.put(0, first);

        final var model = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        final var elements = model.toJson().getAsJsonArray("elements");
        assertTrue(elements.get(0).getAsJsonObject().getAsJsonObject("faces").has("south"));
        assertTrue(elements.get(1).getAsJsonObject().getAsJsonObject("faces").has("north"));
    }

    @Test
    void exportsTextureAndFaceKeysInStableOrder() {
        final JsonObject model = convert("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}
            """);
        final JsonObject faces = model.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(List.of("DOWN", "UP", "NORTH", "SOUTH", "WEST", "EAST", "particle"),
                List.copyOf(model.getAsJsonObject("textures").keySet()));
        assertEquals(List.of("down", "up", "north", "south", "west", "east"), List.copyOf(faces.keySet()));
    }

    @Test
    void generatedItemsAndBlocksResolveTheirParticleFromAnAvailableTexture() {
        var item = geometry("""
                {"origin":[0,0,0],"size":[2,2,2],"uv":{"south":{"uv":[0,0],"uv_size":[2,2]}}}
                """).toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        item.textures().clear();
        item.textures().put(Direction.SOUTH, "example:item/side");
        for (var model : List.of(item.toJson(), item.toBlockModel().model())) {
            var textures = model.getAsJsonObject("textures");
            assertEquals("#SOUTH", textures.get("particle").getAsString());
            assertEquals("example:item/side", textures.get("SOUTH").getAsString());
        }
        item.textures().clear();
        assertFalse(item.toJson().getAsJsonObject("textures").has("particle"));
    }

    @Test
    void repeatedExportsScaleEachUvAxisOnceAndPreserveFlippedFaces() {
        final var model = geometry("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":{"north":{"uv":[8,12],"uv_size":[-4,8]}}}
            """).toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        model.textureSize().setY(64);
        final var first = model.toJson();
        final var uv = first.getAsJsonArray("elements").get(0).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north").getAsJsonArray("uv");
        assertEquals(4F, uv.get(0).getAsFloat());
        assertEquals(3F, uv.get(1).getAsFloat());
        assertEquals(2F, uv.get(2).getAsFloat());
        assertEquals(5F, uv.get(3).getAsFloat());
        assertEquals(first, model.toJson());
    }

    @Test
    void omitsUntexturedJavaElementsAndPreservesSourceCubes() {
        final var geometry = geometry("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":{}},
            {"origin":[2,0,0],"size":[2,2,2],"uv":{"north":{"uv":[0,0],"uv_size":[2,2]}}}
            """);
        final var javaModel = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        final JsonObject model = javaModel.toJson();
        final var elements = model.getAsJsonArray("elements");
        assertEquals(1, elements.size());
        int renderedFaces = 0;
        for (var element : elements) {
            final JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            assertFalse(faces.isEmpty());
            for (var face : faces.entrySet()) {
                renderedFaces++;
                final String texture = face.getValue().getAsJsonObject().get("texture").getAsString();
                assertTrue(texture.startsWith("#"));
                assertTrue(model.getAsJsonObject("textures").has(texture.substring(1)));
            }
        }
        assertEquals(1, renderedFaces);
        assertEquals(0, model.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children").get(0).getAsInt());
        assertEquals(2, geometry.bones().get(0).getCubes().size());
        assertEquals(2, javaModel.bones().get(0).getCubes().size());
        assertTrue(geometry.bones().get(0).getCubes().get(0).getUvMap().getUvMap().isEmpty());
        assertEquals(model, javaModel.toJson());
    }

    @Test
    void scalesAnInsideOutCubeThatReachesPastTheJavaLimit() {
        // MellowCraft's blacksmith helmet layer spans y 22.995 to 32.115 through a negative size and inflate.
        final var geometry = geometry("""
            {"origin":[-4,0,-4],"size":[8,16,8],"uv":{"north":{"uv":[0,0],"uv_size":[8,16]}}},
            {"origin":[3.76,31.315,4.26],"size":[-7.52,-7.52,-7.52],"inflate":-0.8,"uv":{"north":{"uv":[8,8],"uv_size":[8,8]}}}
            """);
        for (var element : geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN)
                .toJson().getAsJsonArray("elements")) {
            for (String corner : new String[] {"from", "to"}) {
                for (var value : element.getAsJsonObject().getAsJsonArray(corner)) {
                    assertTrue(value.getAsFloat() >= -16 && value.getAsFloat() <= 32, corner + " " + value);
                }
            }
        }
    }

    @Test
    void exportsTheVanillaLeashKnotWithTheDefaultBoxOrigin() {
        var knot = geometry("""
                {"origin":[-3,2,-3],"size":[6,8,6]}
                """);
        var explicit = geometry("""
                {"origin":[-3,2,-3],"size":[6,8,6],"uv":[0,0]}
                """);
        assertEquals(explicit.toJavaItemModel("lead", ItemExportOptions.MODERN).toJson(),
                knot.toJavaItemModel("lead", ItemExportOptions.MODERN).toJson());
        assertEquals(1, knot.toJavaMultiItemModel("lead").size());
    }

    @Test
    void usesFaceDimensionsForOmittedUvSizesAndPreservesAuthoredSizes() {
        final var geometry = geometry("""
            {"origin":[0,0,0],"size":[2,3,5],"uv":{
                "north":{"uv":[7,11]},"south":{"uv":[7,11]},
                "east":{"uv":[7,11]},"west":{"uv":[7,11]},
                "up":{"uv":[7,11]},"down":{"uv":[7,11]}}},
            {"origin":[0,0,0],"size":[2,3,5],"uv":{"north":{"uv":[7,11],"uv_size":[-4,6]}}}
            """);
        final var cubes = geometry.bones().get(0).getCubes();
        final var faces = cubes.get(0).getUvMap().getUvMap();
        for (final var face : Direction.values()) {
            final float width = face == Direction.EAST || face == Direction.WEST ? 5 : 2;
            final float height = face == Direction.UP || face == Direction.DOWN ? 5 : 3;
            assertArrayEquals(new Float[] {7F, 11F, 7 + width, 11 + height}, faces.get(face));
        }
        assertArrayEquals(new Float[] {7F, 11F, 3F, 17F}, cubes.get(1).getUvMap().getUvMap()
                .get(Direction.NORTH));
    }

    @Test
    void exportsWhollyInvisibleGeometryWithNoJavaElements() {
        final var geometry = geometry("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":{}}
            """);
        final JsonObject model = geometry.toJavaItemModel("example:item/actor", ItemExportOptions.MODERN).toJson();
        assertTrue(model.getAsJsonArray("elements").isEmpty());
        assertTrue(model.getAsJsonArray("groups").get(0).getAsJsonObject().getAsJsonArray("children").isEmpty());
        assertEquals(1, geometry.bones().get(0).getCubes().size());
    }

    @Test
    void preservesVisibleBoxFacesAndTheirTextureBindings() {
        final JsonObject model = convert("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}
            """);
        final JsonObject faces = model.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(6, faces.size());
        for (var face : faces.entrySet()) {
            final String key = face.getValue().getAsJsonObject().get("texture").getAsString().substring(1);
            assertEquals("example:item/actor", model.getAsJsonObject("textures").get(key).getAsString());
        }
    }

    @Test
    void independentConversionsOfTheSameGeometryProduceIdenticalModelJson() {
        final String cubes = """
            {"origin":[0,0,0],"size":[2,2,2],"uv":{"north":{"uv":[0,0],"uv_size":[2,2]}}},
            {"origin":[2,0,0],"size":[2,2,2],"uv":{"south":{"uv":[2,0],"uv_size":[2,2]}}}
            """;
        final var first = geometry(cubes).toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        final var second = geometry(cubes).toJavaItemModel("example:item/actor", ItemExportOptions.MODERN);
        assertEquals(first.toJson().toString(), second.toJson().toString());
    }

    private static JsonObject convert(final String cubes) {
        return geometry(cubes).toJavaItemModel("example:item/actor", ItemExportOptions.MODERN).toJson();
    }

    private static BedrockGeometryModel geometry(final String cubes) {
        final String json = """
            {"format_version":"1.12.0","minecraft:geometry":[{
                "description":{"identifier":"geometry.example","texture_width":32,"texture_height":32},
                "bones":[{"name":"root","pivot":[0,0,0],"cubes":[%s]}]
            }]}
            """.formatted(cubes);
        return BedrockGeometryParser.parse(json).get(0);
    }

}
