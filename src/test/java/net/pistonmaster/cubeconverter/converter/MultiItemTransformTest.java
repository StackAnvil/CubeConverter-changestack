package net.pistonmaster.cubeconverter.converter;

import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.parser.bedrock.geometry.BedrockGeometryParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiItemTransformTest {
    private static Vector3f transform(String bones, Vector3f point) {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[%s]}]}
                """.formatted(bones)).get(0);
        return transform(geometry.toJavaMultiItemModel("test").get(0), point);
    }

    private static Vector3f center(JavaItemModel item) {
        var element = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        var center = new Vector3f();
        for (int axis = 0; axis < 3; axis++) {
            float low = element.getAsJsonArray("from").get(axis).getAsFloat();
            float high = element.getAsJsonArray("to").get(axis).getAsFloat();
            center.setComponent(axis, (low + high) / 2);
        }
        return center;
    }

    private static Vector3f transform(JavaItemModel item, Vector3f point) {
        final var transform = item.defaultTransformation();
        return point.rotate(transform.right()).mul(transform.scale()).rotate(transform.left()).add(transform.translation());
    }

    @Test
    void splitElementsKeepTheirDirectOwnerWithoutDuplicatingTheHierarchy() {
        var model = BedrockGeometryParser.parse("""
                {"geometry.test":{"bones":[{"name":"body","rotation":[0,0,45]},
                  {"name":"arm","parent":"body","cubes":[{"size":[1,2,3],"uv":[0,0]}]}]}}
                """).get(0);
        var item = model.toJavaMultiItemModel("base").get(0);
        var bone = item.bones().get(0);
        assertEquals("arm", bone.getName());
        assertEquals("", bone.getParent());
        assertEquals("arm", bone.getCubes().values().iterator().next().getParent());
        assertEquals("body", model.bones().get(1).getParent());
    }

    @Test
    void rejectsSelfReferencesAndLongerCyclesButAllowsMissingParents() {
        for (String bones : new String[]{
                """
                {"name":"body","parent":"body"}
                """,
                """
                {"name":"a","parent":"b"},{"name":"b","parent":"a"}
                """}) {
            final var geometry = BedrockGeometryParser.parse("""
                    {"minecraft:geometry":[{"bones":[%s]}]}
                    """.formatted(bones)).get(0);
            assertThrows(IllegalArgumentException.class, () -> geometry.toJavaMultiItemModel("test"));
        }
        final var point = transform("""
                {"name":"body","parent":"missing","rotation":[0,0,90],"cubes":[
                  {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}]}
                """, new Vector3f(1, 0, 0));
        assertTrue(point.equals(new Vector3f(0, 1, 0), 0.0001F), point::toString);
    }

    @Test
    void rotatesAroundTheCubePivotBeforeTheParentRotation() {
        final var point = transform("""
                {"name":"body","rotation":[0,0,90],"cubes":[
                  {"origin":[1,0,0],"size":[2,2,2],"pivot":[1,1,0],"rotation":[90,0,0],"uv":[0,0]}]}
                """, new Vector3f(-1, 2, 0));
        assertTrue(point.equals(new Vector3f(-1, -1, -1), 0.0001F), point::toString);
    }

    @Test
    void keepsSeparateCubesInModelSpaceAfterInflation() {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[{"name":"body","cubes":[
                  {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]},
                  {"origin":[9,5,3],"size":[2,2,2],"inflate":0.5,"uv":[0,0]}]}]}]}
                """).get(0);
        final var models = geometry.toJavaMultiItemModel("test");
        assertTrue(models.size() == 2);
        for (int i = 0; i < models.size(); i++) {
            final var center = center(models.get(i));
            assertTrue(center.equals(i == 0 ? new Vector3f(7, 1, 9) : new Vector3f(-2, 6, 12)), center::toString);
        }
    }

    @Test
    void rotatesTheOffsetOfADistantCubeAndKeepsItsElementInBounds() {
        final var geometry = BedrockGeometryParser.parse("""
                {"minecraft:geometry":[{"bones":[{"name":"body","rotation":[0,0,90],"cubes":[
                  {"origin":[40,4,0],"size":[80,2,2],"uv":[0,0]}]}]}]}
                """).get(0);
        final var model = geometry.toJavaMultiItemModel("test").get(0);
        final var element = model.toJson().getAsJsonArray("elements").get(0).getAsJsonObject();
        for (String endpoint : new String[]{"from", "to"}) {
            for (var value : element.getAsJsonArray(endpoint)) {
                assertTrue(value.getAsFloat() >= -16 && value.getAsFloat() <= 32);
            }
        }
        final float width = element.getAsJsonArray("to").get(0).getAsFloat() - element.getAsJsonArray("from").get(0).getAsFloat();
        assertTrue(Math.abs(width * model.defaultTransformation().scale().x - 80) < 0.0001F);
        final var center = model.defaultTransformation().translation();
        assertTrue(center.equals(new Vector3f(-5, -80, 1), 0.0001F), center::toString);
    }

    @Test
    void rotatesChildBonesAroundTheAuthoredParentPivot() {
        final var point = transform("""
                {"name":"root","pivot":[2,3,0],"rotation":[0,0,90]},
                {"name":"arm","parent":"root","pivot":[4,1,0],"cubes":[
                  {"origin":[3,3,0],"size":[1,1,1],"uv":[0,0]}]}
                """, new Vector3f(-3, 3, 0));
        assertTrue(point.equals(new Vector3f(-2, 2, 0), 0.0001F), point::toString);
    }

    @Test
    void caseVariantsOfAnExistingParentDoNotCreateASelfReference() {
        for (String parent : new String[]{"Head", "hEaD"}) {
            var model = BedrockGeometryParser.parse("""
                    {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                      {"name":"Head"},{"name":"head","parent":"%s",
                       "cubes":[{"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}]}]}]}
                    """.formatted(parent)).get(0);
            assertEquals(1, model.toJavaMultiItemModel("test").size());
        }
    }

    @Test
    void splitTransformRotatesTheExportedCenterInJavaAxisOrder() {
        var geometry = BedrockGeometryParser.parse("""
                {"format_version":"1.21.0","minecraft:geometry":[{"bones":[
                  {"name":"body","rotation":[90,90,0],"cubes":[
                    {"origin":[2,1,0],"size":[2,2,2],"uv":[0,0]}]}
                ]}]}
                """).get(0);
        var item = geometry.toJavaMultiItemModel("base").get(0);
        // The Java element is centered on (-3, 2, 1) relative to (8, 0, 8).
        var center = transform(item, center(item).sub(8, 0, 8));
        assertTrue(center.equals(new Vector3f(2, 1, -3), 0.0001F), center::toString);
    }
}
