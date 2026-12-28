package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BedrockGeometryParentTest {
    @Test
    void nullRootParentsDoNotDiscardTheGeometryOrItsChildHierarchy() {
        for (final String parent : new String[]{"", " ,\"parent\":null"}) {
            final var models = BedrockGeometryParser.parse("""
                    {"format_version":"1.12.0","minecraft:geometry":[{
                      "description":{"identifier":"geometry.test","texture_width":64,"texture_height":64},
                      "bones":[{"name":"root"%s},{"name":"child","parent":"root"}]}]}
                    """.formatted(parent));
            assertEquals(1, models.size());
            final var bones = models.get(0).bones();
            assertEquals(2, bones.size());
            assertEquals("", bones.get(0).getParent());
            assertEquals("root", bones.get(1).getParent());
        }
    }

    @Test
    void parentReferencesResolveForwardWithoutChangingDeclaredNames() {
        var skeleton = """
                {"bones":[{"name":"Cuff","parent":"rightArm"},{"name":"RightArm","parent":"NÖDE"},
                         {"name":"Nöde"},{"name":"NÖde","parent":"missing"}]}
                """;
        for (String document : new String[]{"{\"geometry.test\":" + skeleton + "}",
                "{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[" + skeleton + "]}"}) {
            var bones = BedrockGeometryParser.parse(document).get(0).bones();
            assertEquals("RightArm", bones.get(0).getParent());
            assertEquals("RightArm", bones.get(1).getName());
            assertEquals("NÖde", bones.get(1).getParent());
            assertEquals("missing", bones.get(3).getParent());
        }
    }

    @Test
    void legacySelfParentUsesTheSameNameRulesAsItsChildren() {
        var model = BedrockGeometryParser.parse("""
                {"geometry.test":{"bones":[{"name":"Base","parent":"BASE"},{"name":"tip","parent":"base"}]}}
                """).get(0);
        assertEquals("", model.bones().get(0).getParent());
        assertEquals("Base", model.bones().get(1).getParent());
    }

    @Test
    void laterBoneDeclarationsOverrideOnlyTheTransformsTheySupply() {
        var model = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"Head","pivot":[1,0,0],"rotation":[0,0,90]},
                  {"name":"tip","parent":"hEaD"},
                  {"name":"head","parent":"Head","pivot":[2,0,0]},
                  {"name":"Arm","pivot":[3,0,0],"rotation":[0,0,90]},
                  {"name":"Arm","rotation":[0,0,0]}]}]}
                """).get(0);
        assertEquals(3, model.bones().size());
        var head = model.bones().get(0);
        assertEquals(2, head.getPivot().getX());
        assertEquals(90, head.getRotation().getZ());
        assertEquals("", head.getParent());
        assertEquals(head.getName(), model.bones().get(1).getParent());
        assertEquals(3, model.bones().get(2).getPivot().getX());
        assertEquals(0, model.bones().get(2).getRotation().getZ());
    }

    @Test
    void repeatedModernBonesKeepBothShapesAndBothLocatorNames() {
        var document = BedrockGeometryParser.document("""
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"Trial","cubes":[{"origin":[-5,0,0],"size":[1,1,1],"inflate":3}],"locators":{"one":[-5,0,0]}},
                  {"name":"trial","reset":true,"cubes":[{"origin":[4,0,0],"size":[1,1,1],"inflate":3}],
                   "inflate":2,"locators":{"two":[5,0,0],"one":[8,0,0]}}]}]}
                """);
        var original = document.deepCopy();
        var bone = BedrockGeometryParser.parse(document).get(0).bones().get(0);
        assertEquals(2, bone.getCubes().size());
        assertEquals(2, bone.getCubes().get(0).getInflate());
        assertEquals(3, bone.getCubes().get(1).getInflate());
        var locators = bone.getGeometry().locators();
        assertEquals(-5, locators.get("one").offset().getX());
        assertEquals(5, locators.get("two").offset().getX());
        assertEquals(original, document);
    }

    @Test
    void zeroBoneInflationLeavesAccumulatedCubesAndTheirDefaultsIntact() {
        var bone = BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"Trial","inflate":1,"cubes":[{"size":[1,1,1],"inflate":3}]},
                  {"name":"trial","inflate":2,"cubes":[{"size":[1,1,1]},{"size":[1,1,1],"inflate":0}]},
                  {"name":"TRIAL","inflate":0,"cubes":[{"size":[1,1,1]}]}]}]}
                """).get(0).bones().get(0);
        assertEquals(2, bone.getCubes().get(0).getInflate());
        assertEquals(2, bone.getCubes().get(1).getInflate());
        assertEquals(0, bone.getCubes().get(2).getInflate());
        assertEquals(0, bone.getCubes().get(3).getInflate());
    }
}
