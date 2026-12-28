package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.converter.TextureMeshExporter;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;

class TextureMeshExportTest {
    @Test
    void exportsCutoutsOrExtrudedOpaqueTexelsWithoutChangingTheGeometry() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":4,"texture_height":2},
                  "bones":[{"name":"bow","texture_meshes":[{"texture":"icon","position":[2,1,0],
                  "local_pivot":[1,0,0],"scale":[2,1,1],"use_pixel_depth":true}]},
                  {"name":"hidden","neverRender":true,"texture_meshes":["icon"]}]}]}
                """).get(0);
        assertFalse(TextureMeshExporter.cubes(model.bones().get(1), model, 0).iterator().hasNext());
        var original = model.toJson();
        var item = model.toJavaItemModel("base", ItemExportOptions.MODERN);
        item.materialTextures().put("icon", "test:bow");
        var elements = item.toJson().getAsJsonArray("elements");
        assertEquals(1, elements.size());
        var faces = elements.get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(2, faces.size());
        assertEquals("#material_icon", faces.getAsJsonObject("up").get("texture").getAsString());
        assertEquals(1, model.toJavaMultiItemModel("base").size());

        model.textureMeshSprites().put("icon", new BedrockGeometryModel.Sprite(4, 2, (x, z) -> x == 1 ? 2 : 1));
        var parts = model.toJavaMultiItemModel("base");
        assertEquals(2, parts.size());
        var cube = parts.get(0).bones().get(0).getCubes().values().iterator().next();
        assertEquals(3F, cube.getPosition().getX());
        assertEquals(0.25F, cube.getSize().getY());
        assertArrayEquals(new Float[]{1.5F, .5F, 1.5F, .5F}, cube.getUvMap().getUvMap().get(Direction.NORTH));
        assertEquals(2, model.toJavaItemModel("base", ItemExportOptions.MODERN).toJson().getAsJsonArray("elements").size());
        assertEquals(original, model.toJson());
    }

    @Test
    void allSpritesAndFallbacksOnTheBoneShareOneOutputLimit() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":2,"texture_height":1},"bones":[
                  {"name":"body","cubes":[{"origin":[0,0,0],"size":[1,1,1],"uv":[0,0]}],
                   "texture_meshes":["icon","icon","missing","clear"]}]}]}
                """).get(0);
        var bone = model.bones().get(0);
        model.textureMeshSprites().put("icon", new BedrockGeometryModel.Sprite(2, 1, (x, y) -> x == 0 ? 2 : 1));
        model.textureMeshSprites().put("clear", new BedrockGeometryModel.Sprite(1, 1, (x, y) -> 0));
        assertThrows(IllegalArgumentException.class, () -> TextureMeshExporter.cubes(bone, model, 1));
        assertThrows(IllegalArgumentException.class, () -> TextureMeshExporter.cubes(bone, model, 2));
        var expanded = TextureMeshExporter.cubes(bone, model, 3);
        assertEquals(3, StreamSupport.stream(expanded.spliterator(), false).count());

        var layer = TextureMeshExporter.layerCubes(bone, model, 2);
        assertEquals(2, StreamSupport.stream(layer.spliterator(), false).count());
        for (var cube : layer) assertTrue(cube.getUvMap().getMaterialInstances().isEmpty());
        assertEquals(1, bone.getCubes().size());
    }

    @Test
    void missingSpritesHonorZeroAndRejectNegativeLimits() {
        var model = BedrockGeometryModel.fromJson("""
                {"minecraft:geometry":[{"description":{"texture_width":2,"texture_height":1},"bones":[
                  {"name":"body","texture_meshes":["icon"]}]}]}
                """).get(0);
        var bone = model.bones().get(0);
        assertThrows(IllegalArgumentException.class, () -> TextureMeshExporter.cubes(bone, model, -1));
        assertThrows(IllegalArgumentException.class, () -> TextureMeshExporter.cubes(bone, model, 0));
    }
}
