package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.converter.ItemExportResult;
import net.pistonmaster.cubeconverter.converter.ItemExporter;
import net.pistonmaster.cubeconverter.geometry.ModelFit;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ItemDisplayTransformTest {
    @Test
    void oneOutOfRangeAxisResetsJustThatDisplayVector() {
        var geometry = BedrockGeometryModel.fromJson("""
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "item_display_transforms":{"gui":{"translation":[1,81,3],"scale":[2,-1,3],"rotation":[-360,15,360],
                   "rotation_pivot":[-80,80,0],"scale_pivot":[-81,0,20]},
                   "fixed":{"translation":[80,-80,1],"rotation":[30,361,0],"scale":[4,0,2]},
                   "head":{"scale":[2,4.1,1]}}}]}
                """).get(0);
        var transforms = geometry.itemDisplayTransforms();
        var gui = transforms.get("gui");
        assertArrayEquals(new float[]{0, 0, 0}, gui.translation().toArray());
        assertArrayEquals(new float[]{.625F, .625F, .625F}, gui.scale().toArray());
        assertArrayEquals(new float[]{-360, 15, 360}, gui.rotation().toArray());
        assertArrayEquals(new float[]{-80, 80, 0}, gui.rotationPivot().toArray());
        assertArrayEquals(new float[]{0, 0, 0}, gui.scalePivot().toArray());
        var fixed = transforms.get("fixed");
        assertArrayEquals(new float[]{80, -80, 1}, fixed.translation().toArray());
        assertArrayEquals(new float[]{0, 0, 0}, fixed.rotation().toArray());
        assertArrayEquals(new float[]{4, 0, 2}, fixed.scale().toArray());
        assertArrayEquals(new float[]{1, 1, 1}, transforms.get("head").scale().toArray());
    }

    @Test
    void incompleteContextsKeepTheirOwnBedrockDefaultsAcrossExport() {
        var model = BedrockGeometryModel.fromJson("""
                {"format_version":"1.26.40","minecraft:geometry":[{"description":{"identifier":"geometry.prop"},
                 "item_display_transforms":{"gui":{"fit_to_frame":false},"firstperson_lefthand":{},
                 "thirdperson_righthand":{"translation":[0,1,0]},"thirdperson_lefthand":{},"ground":{},
                 "fixed":{"scale":[1,1,1]},"shelf":{},"embedded":{}}}]}
                """).get(0);
        for (var geometry : new BedrockGeometryModel[]{model, BedrockGeometryModel.fromJson(model.toJson()).get(0)}) {
            var transforms = geometry.itemDisplayTransforms();
            assertArrayEquals(new float[]{30, 45, 0}, transforms.get("gui").rotation().toArray());
            assertEquals(.625F, transforms.get("gui").scale().getX());
            assertEquals(-135F, transforms.get("firstperson_lefthand").rotation().getY());
            assertEquals(70F, transforms.get("thirdperson_righthand").rotation().getX());
            assertEquals(1F, transforms.get("thirdperson_righthand").translation().getY());
            assertEquals(2.5F, transforms.get("thirdperson_lefthand").translation().getY());
            assertEquals(.75F, transforms.get("embedded").scale().getX());
            assertEquals(.5F, transforms.get("shelf").scale().getX());
            assertEquals(1F, transforms.get("fixed").scale().getX());
            var ground = geometry.toJavaItemModel("base", ItemExportOptions.MODERN).display().getAsJsonObject("ground");
            assertEquals(.25F, ground.getAsJsonArray("scale").get(0).getAsFloat());
            assertEquals(3F, ground.getAsJsonArray("translation").get(1).getAsFloat());
        }
    }

    @Test
    void unversionedDisplayContextsAreWrittenWithAFormatThatCanLoadThem() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},
                 "item_display_transforms":{"shelf":{},"embedded":{},"fixed":{}}}]}
                """).get(0);
        assertEquals("1.26.40", model.toJson().get("format_version").getAsString());
        model.itemDisplayTransforms().remove("shelf");
        assertEquals("1.21.110", model.toJson().get("format_version").getAsString());
        model.itemDisplayTransforms().remove("embedded");
        assertEquals("1.21.20", model.toJson().get("format_version").getAsString());
    }

    @Test
    void embeddedStartsUsingAuthoredValuesAtFormat121110() {
        var input = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.prop"},
                 "item_display_transforms":{"embedded":{"scale":[2,2,2]}}}]}
                """;
        var old = BedrockGeometryModel.fromJson(input.formatted("1.21.109")).get(0);
        var modern = BedrockGeometryModel.fromJson(input.formatted("1.21.110")).get(0);
        assertEquals(.75F, old.displayTransform("embedded").scale().getX());
        assertEquals(2, old.itemDisplayTransforms().get("embedded").scale().getX());
        assertEquals(2, modern.displayTransform("embedded").scale().getX());

        var restored = BedrockGeometryModel.fromJson(old.toJson()).get(0);
        assertEquals(.75F, restored.displayTransform("embedded").scale().getX());
        assertEquals(2, restored.itemDisplayTransforms().get("embedded").scale().getX());
        assertEquals(old.sourceVersion(), restored.sourceVersion());
        var current = BedrockGeometryModel.fromJson(modern.toJson()).get(0);
        assertEquals(2, current.displayTransform("embedded").scale().getX());
    }

    @Test
    void onlyOlderShelfDisplaysInheritTheFixedTransform() {
        var input = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.prop"},
                 "item_display_transforms":{"fixed":{"translation":[0,6,0]}}}]}
                """;
        var old = BedrockGeometryModel.fromJson(input.formatted("1.26.39")).get(0);
        var modern = BedrockGeometryModel.fromJson(input.formatted("1.26.40")).get(0);
        assertEquals(6, old.displayTransform("shelf").translation().getY());
        old.displayTransform("shelf").translation().setY(4);
        assertEquals(6, old.displayTransform("fixed").translation().getY());
        assertEquals(0, modern.displayTransform("shelf").translation().getY());
        assertFalse(old.itemDisplayTransforms().containsKey("shelf"));
        assertEquals("1.26.39", old.toJson().get("format_version").getAsString());
        old.displayTransform("firstperson_righthand").scale().setX(1);
        assertEquals(.4F, modern.displayTransform("firstperson_righthand").scale().getX());
    }

    @Test
    void framesRotatedElementsInScreenSpace() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                  {"origin":[-4,0,-2],"size":[8,8,4],"rotation":[0,0,45]}]}],
                  "item_display_transforms":{"gui":{"fit_to_frame":true,"rotation":[0,0,0]}}}]}
                """).get(0);
        var gui = model.toJavaItemModel("base", ItemExportOptions.MODERN).display().getAsJsonObject("gui");
        assertEquals(Math.sqrt(2), gui.getAsJsonArray("scale").get(0).getAsDouble(), .0001);
        assertEquals(4 * Math.sqrt(2), gui.getAsJsonArray("translation").get(1).getAsDouble(), .0001);
    }

    @Test
    void keepsModernVersionsAndRaisesOlderOnesForEditedFaceRotations() {
        for (String version : new String[]{"1.12.0", "1.26.40"}) {
            var model = BedrockGeometryModel.fromJson("""
                    {"format_version":"%s","minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                      {"size":[4,4,4],"uv":{"north":{"uv":[1,2]}}}]}]}]}
                    """.formatted(version)).get(0);
            assertEquals(version, model.toJson().get("format_version").getAsString());
            model.bones().get(0).getCubes().get(0).getUvMap().rotate(Direction.NORTH, 1);
            assertEquals(version.equals("1.12.0") ? "1.21.0" : version, model.toJson().get("format_version").getAsString());
        }
    }

    @Test
    void framesAllVisiblePartsTogetherAndReportsUnsupportedDisplayContexts() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[
                  {"origin":[0,0,0],"size":[4,4,4]},{"origin":[4,0,0],"size":[4,4,4]},
                  {"origin":[20,0,0],"size":[1,1,1],"uv":{}}]}],
                  "item_display_transforms":{"gui":{"rotation":[0,0,0]},"shelf":{},"embedded":{}}}]}
                """).get(0);
        var result = ItemExporter.exportWithDiagnostics(Map.of(), model, ItemExportOptions.MODERN, ModelFit.JAVA_ITEM);
        var gui = result.model().display().getAsJsonObject("gui");
        assertEquals(2F, gui.getAsJsonArray("scale").get(0).getAsFloat());
        assertEquals(8F, gui.getAsJsonArray("translation").get(0).getAsFloat());
        assertEquals(12F, gui.getAsJsonArray("translation").get(1).getAsFloat());
        assertEquals(2, result.diagnostics().stream()
                .filter(d -> d.issue() == ItemExportResult.Issue.UNSUPPORTED_DISPLAY_CONTEXT).count());
        for (var part : model.toJavaMultiItemModel("base")) assertEquals(gui, part.display().get("gui"));
    }

    @Test
    void declaresTheRequiredVersionOnlyWhileDisplayTransformsArePresent() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"item_display_transforms":{"gui":{"scale":[2,2,2]}}}]}
                """).get(0);
        var saved = model.toJson();
        assertEquals("1.21.20", saved.get("format_version").getAsString());
        assertEquals(2F, BedrockGeometryModel.fromJson(saved).get(0).itemDisplayTransforms().get("gui").scale().getX());
        model.itemDisplayTransforms().clear();
        assertEquals("1.21.0", model.toJson().get("format_version").getAsString());
    }

    @Test
    void foldsSeparatePivotsIntoTranslationWithoutLosingBedrockOnlyContexts() {
        var source = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"bones":[{"name":"b","cubes":[{"size":[1,2,3],"uv":[0,0]}]}],
                 "item_display_transforms":{"gui":{"fit_to_frame":false,"rotation":[0,0,90],"rotation_pivot":[1,0,0],
                 "translation":[2,0,0],"scale":[2,1,1],"scale_pivot":[3,0,0]},
                 "shelf":{"translation":[0,2,0]},"ground":{"translation":[0,1,0]}}}]}
                """).get(0);
        var geometry = BedrockGeometryModel.fromJson(source.toJson()).get(0);
        assertEquals(2F, geometry.itemDisplayTransforms().get("shelf").translation().getY());
        var display = geometry.toJavaItemModel("skin", ItemExportOptions.MODERN).toJson().getAsJsonObject("display");
        var translation = display.getAsJsonObject("gui").getAsJsonArray("translation");
        assertEquals(3F, translation.get(0).getAsFloat(), .0001F);
        assertEquals(-4F, translation.get(1).getAsFloat(), .0001F);
        assertFalse(display.has("shelf"));
        assertEquals(.25F, display.getAsJsonObject("ground").getAsJsonArray("scale").get(1).getAsFloat());
        assertEquals(display, geometry.toJavaMultiItemModel("skin").get(0).toJson().get("display"));
    }
}
