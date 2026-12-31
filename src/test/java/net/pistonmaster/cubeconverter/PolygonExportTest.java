package net.pistonmaster.cubeconverter;

import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PolygonExportTest {
    @Test
    void exportsHorizontalQuadAndTaperedTriangleButSkipsDegenerateFaces() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.mesh":{"texturewidth":16,"textureheight":16,"bones":[{"name":"fin","poly_mesh":{
                  "normalized_uvs":true,"positions":[[0,0,0],[4,0,0],[4,0,2],[0,0,2]],"normals":[[0,-1,0]],
                  "uvs":[[0,0],[1,0],[1,1],[0,1]],"polys":[[[3,0,3],[0,0,0],[1,0,1],[2,0,2]],
                  [[3,0,3],[0,0,0],[1,0,1]],[[0,0,0],[0,0,1],[1,0,2]]]}}]}}
                """).get(0);
        var original = model.toJson();
        var item = model.toJavaItemModel("base", ItemExportOptions.MODERN);
        assertEquals(3, item.toJson().getAsJsonArray("elements").size());
        var cubes = item.bones().get(0).getCubes().values().iterator();
        var quad = cubes.next();
        assertEquals(90F, quad.getRotation().getX(), .001F);
        assertArrayEquals(new Float[]{0F, 0F, 16F, 16F}, quad.getUvMap().getUvMap().get(Direction.NORTH));
        assertEquals(3F, cubes.next().getSize().getX());
        assertEquals(1F, cubes.next().getSize().getX());
        assertEquals(3, model.toJavaMultiItemModel("base").size());
        assertEquals(original, model.toJson());
    }

    @Test
    void textureAxisDoesNotChangeTheDiagonalOfAFoldedQuad() {
        var mesh = """
                {"geometry.mesh":{"texturewidth":16,"textureheight":16,"bones":[{"name":"fin","poly_mesh":{
                  "normalized_uvs":true,"positions":[[0,0,0],[0,4,0],[4,4,2],[4,0,0]],"normals":[[0,0,1]],
                  "uvs":[[0,0],[0,1],[1,1],[1,0]],"polys":[%s]}}]}}
                """;
        var quad = BedrockGeometryModel.fromJson(mesh.formatted("[[0,0,0],[1,0,1],[2,0,2],[3,0,3]]")).get(0);
        var triangles = BedrockGeometryModel.fromJson(mesh.formatted(
                "[[0,0,0],[2,0,2],[3,0,3]],[[0,0,0],[1,0,1],[2,0,2]]")).get(0);
        assertEquals(triangles.toJavaItemModel("base", ItemExportOptions.MODERN).toJson(),
                quad.toJavaItemModel("base", ItemExportOptions.MODERN).toJson());
    }

    @Test
    void wideShallowTrianglesKeepTheirSilhouetteAndTextureExtent() {
        var model = BedrockGeometryModel.fromJson("""
                {"geometry.mesh":{"texturewidth":16,"textureheight":16,"bones":[{"name":"fin","poly_mesh":{
                  "normalized_uvs":true,"positions":[[0,0,0],[16,0,0],[0,1,0]],"normals":[[0,0,1]],
                  "uvs":[[0,0],[1,0],[0,1]],"polys":[[[0,0,0],[1,0,1],[2,0,2]]]}}]}}
                """).get(0);
        var item = model.toJavaItemModel("base", ItemExportOptions.MODERN);
        var rows = item.bones().get(0).getCubes().values();
        double area = 0;
        for (var row : rows) {
            var size = row.getSize();
            area += size.getX() * size.getY();
            float y = row.getPosition().getY();
            assertEquals(16 * (1 - y), size.getX(), 1);
            assertEquals(16 * (1 - y - size.getY()), size.getX(), 1);
        }
        assertEquals(8, area, .001);
        assertTrue(rows.stream().anyMatch(row -> row.getUvMap().getUvMap().get(Direction.NORTH)[2] >= 15));
    }
}
