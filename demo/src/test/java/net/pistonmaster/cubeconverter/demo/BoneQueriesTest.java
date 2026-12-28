package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.JavaValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BoneQueriesTest {
    private static final String GEOMETRY = """
            {"format_version":"1.12.0","minecraft:geometry":[{
              "description":{"identifier":"geometry.actor","texture_width":32,"texture_height":32},
              "bones":[{"name":"base","pivot":[0,8,0]},
                       {"name":"head","parent":"base","pivot":[2,3,4],"rotation":[10,20,30]},
                       {"name":"foot","pivot":[0,0,0],"cubes":[{"origin":[1,2,3],"size":[3,4,2],"uv":[0,0]}]}]}]}
            """;

    @Test
    void preAnimationReadsRestOriginRotationAndBoneLocalBounds() {
        var viewer = new Viewer(GEOMETRY, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"test:actor",
                  "queryable_geometry":"geometry.actor","scripts":{"pre_animation":[
                    "v.origin=q.bone_origin('head');",
                    "v.angle=q.bone_rotation('head');",
                    "v.bounds=q.bone_aabb('foot');"]}}}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(2, viewer.number("v.origin.x"));
        assertEquals(21, viewer.number("v.origin.y"));
        assertEquals(4, viewer.number("v.origin.z"));
        assertEquals(3, viewer.number("q.get_default_bone_pivot('head','y')"));
        assertEquals(0, viewer.number("q.get_default_bone_pivot('HEAD','y')"));
        assertEquals(0, viewer.number("q.get_default_bone_pivot('head','Y')"));
        assertEquals(Math.nextDown(10F), viewer.number("v.angle.x"));
        assertEquals(Math.nextDown(20F), viewer.number("v.angle.y"));
        assertEquals(30, viewer.number("v.angle.z"), .001F);
        assertEquals(0, viewer.number("v.bounds.min.x"));
        assertEquals(-6, viewer.number("v.bounds.min.y"));
        assertEquals(0, viewer.number("v.bounds.min.z"));
        assertEquals(4, viewer.number("v.bounds.max.x"));
        assertEquals(0, viewer.number("v.bounds.max.y"));
        assertEquals(5, viewer.number("v.bounds.max.z"));
    }

    @Test
    void changingActorsClearsThePreviousGeometryAndPose() {
        var viewer = new Viewer(GEOMETRY, 0);
        viewer.variant(GEOMETRY.replace("geometry.actor", "geometry.alt").replace("[2,3,4]", "[7,3,4]"), 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"test:alt",
                  "geometry":{"other":"geometry.alt"},"queryable_geometry":"Geometry.other"}}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(7, viewer.number("t.origin=q.bone_origin('head');return t.origin.x;"));
        assertEquals(7, viewer.number("t.pose=q.bone_orientation_trs('head');return t.pose.t.x;"), .001F);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"test:main"}}}}
                """);
        assertEquals(2, viewer.number("t.origin=q.bone_origin('head');return t.origin.x;"));
        assertEquals(0, viewer.number("t.pose=q.bone_orientation_trs('head');return t.pose.t.x;"));
        viewer.draw(1, 0, Map.of());
        viewer.animate("");
        assertEquals(0, viewer.number("t.pose=q.bone_orientation_trs('head');return t.pose.t.x;"));
    }

    @Test
    void locatorOffsetsUseTheRestPivotAndTheRootModelOfAnAttachment() throws Exception {
        String model = """
                {"format_version":"1.12.0","minecraft:geometry":[{
                 "description":{"identifier":"geometry.actor","texture_width":32,"texture_height":32},
                 "bones":[{"name":"arm","pivot":[1,6,2],"rotation":[0,45,0],"locators":{"joint":[2,3,4]}}]}]}
                """;
        var holder = Scope.standard();
        var hostQueries = new MutableObjectBinding();
        new BoneQueries(hostQueries, new MutableObjectBinding()).select(BedrockGeometryModel.fromJson(model).get(0));
        holder.set("query", hostQueries);
        var item = Scope.standard();
        var functions = new MutableObjectBinding();
        var context = new MutableObjectBinding();
        var bindings = new BoneQueries(functions, context);
        bindings.select(BedrockGeometryModel.fromJson(model.replace("[1,6,2]", "[0,0,0]")).get(0));
        item.set("q", functions);
        assertEquals(3, MoLangEngine.eval(item, "q.get_root_locator_offset('joint','y')").getAsNumber());
        context.set("owning_entity", new JavaValue(holder));
        assertEquals(-3, MoLangEngine.eval(item, "q.get_root_locator_offset('joint',1)").getAsNumber());
        assertEquals(3, MoLangEngine.eval(item, "q.get_locator_offset('joint','y')").getAsNumber());
        assertEquals(0, MoLangEngine.eval(item, "q.get_locator_offset('JOINT',1)").getAsNumber());
        assertEquals(0, MoLangEngine.eval(item, "q.get_locator_offset('joint','Y')").getAsNumber());
    }

    @Test
    void initializationSeesBoneMetadataBeforePivotsAndLocatorsAreAvailable() {
        var viewer = new Viewer(GEOMETRY.replace("\"name\":\"head\"",
                "\"name\":\"head\",\"locators\":{\"hat\":[2,6,4]}"), 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"test:actor",
                  "queryable_geometry":"geometry.actor","scripts":{
                    "initialize":["v.origin=q.bone_origin('head');","v.initial=q.get_default_bone_pivot('head',1);",
                                  "v.hat=q.get_locator_offset('hat','y');"],
                    "pre_animation":["v.pivot=q.get_default_bone_pivot('head',1);",
                                     "v.now=q.get_root_locator_offset('hat','y');"]}}}}}
                """);
        for (float time : new float[]{1, 0}) {
            viewer.draw(time, 0, Map.of());
            assertEquals(2, viewer.number("v.origin.x"));
            assertEquals(0, viewer.number("v.initial??42"));
            assertEquals(0, viewer.number("v.hat??42"));
            assertEquals(3, viewer.number("v.pivot"));
            assertEquals(3, viewer.number("v.now"));
        }
    }

    @Test
    void orientationIncludesParentsAndIgnoresEntityScale() {
        var viewer = new Viewer(GEOMETRY, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"test:actor",
                  "animations":{"pose":"animation.pose"},"scripts":{"scale":2,"animate":["pose"],
                    "pre_animation":["v.previous=q.bone_orientation_trs('head');"]}}}},
                 "clips":{"animation.pose":{"loop":true,"bones":{"base":{"position":[5,7,9]},
                   "head":{"scale":[2,3,4]}}}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(0, viewer.number("v.previous.t.x"));
        assertEquals(1, viewer.number("v.previous.s.y"));
        viewer.draw(1, 0, Map.of());
        assertEquals(7, viewer.number("v.previous.t.x"), .001F);
        assertEquals(10, viewer.number("v.previous.t.y"), .001F);
        assertEquals(13, viewer.number("v.previous.t.z"), .001F);
        assertEquals(10, viewer.number("v.previous.r.x"), .001F);
        assertEquals(20, viewer.number("v.previous.r.y"), .001F);
        assertEquals(30, viewer.number("v.previous.r.z"), .001F);
        assertEquals(2, viewer.number("v.previous.s.x"), .001F);
        assertEquals(3, viewer.number("v.previous.s.y"), .001F);
        assertEquals(4, viewer.number("v.previous.s.z"), .001F);
        viewer.draw(0, 0, Map.of());
        assertEquals(0, viewer.number("v.previous.t.x"));
    }

    @Test
    void missingBonesHaveZeroBoundsAndAnIdentityTransform() {
        var viewer = new Viewer(GEOMETRY, 0);
        viewer.number("v.b=q.bone_aabb('missing'); v.o=q.bone_origin('missing'); v.p=q.bone_orientation_trs('missing');");
        assertEquals(0, viewer.number("v.b.min.x??99"));
        assertEquals(0, viewer.number("v.b.max.y??99"));
        assertEquals(0, viewer.number("v.o.y??99"));
        assertEquals(0, viewer.number("v.p.t.x??99"));
        assertEquals(0, viewer.number("v.p.r.y??99"), 0F);
        assertEquals(1, viewer.number("v.p.s.z??99"));
    }

    @Test
    void theMatrixIncludesThePivotAndAnInheritedRotation() throws Exception {
        var model = BedrockGeometryModel.fromJson(GEOMETRY).get(0);
        var head = model.bones().get(1);
        var functions = new MutableObjectBinding();
        var binding = new BoneQueries(functions, new MutableObjectBinding());
        binding.select(model);
        var parent = new Matrix4f().rotateZ((float) -Math.PI / 2);
        binding.capture(model, Map.of(head, parent));
        var scope = Scope.standard();
        scope.set("q", functions);
        assertEquals(0, MoLangEngine.eval(scope, "v.matrix=q.bone_orientation_matrix('head');return v.matrix?1:0;").getAsNumber());
        var value = (BoneQueries.Orientation) MoLangEngine.eval(scope, "q.bone_orientation_matrix('head')");
        var matrix = value.matrix();
        assertEquals(3, matrix.m30(), .001F);
        assertEquals(-2, matrix.m31(), .001F);
        assertEquals(4, matrix.m32(), .001F);
        assertEquals(0, parent.m30());
    }

    @Test
    void yQuarterTurnsKeepTheSameEulerBranchAsBedrock() {
        for (float y : new float[]{89.999F, 90, 90.001F, -90}) {
            var viewer = new Viewer(GEOMETRY, 0);
            viewer.animate("""
                    {"loop":true,"bones":{"base":{"rotation":[0,%s,0]}}}
                    """.formatted(y));
            var frame = viewer.draw(0, 0, Map.of());
            viewer.number("v.p=q.bone_orientation_trs('base');");
            float angle = Math.abs(y) < 90 ? 0 : 180;
            assertEquals(angle, viewer.number("v.p.r.x"), .001F);
            assertEquals(angle, viewer.number("v.p.r.z"), .001F);
            assertEquals(Math.cos(Math.toRadians(y)), frame.poses().get("geometry.actor")[0][0], 1E-6);
        }
    }

    @Test
    void rotatedBonesKeepInflatedBoundsRelativeToTheirPivot() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                 "description":{"identifier":"geometry.actor","texture_width":32,"texture_height":32},
                 "bones":[{"name":"arm","pivot":[4,2,5],"rotation":[30,0,0],
                   "cubes":[{"origin":[1,2,3],"size":[3,4,2],"inflate":1,"uv":[0,0]}]}]}]}
                """, 0);
        viewer.number("v.b=q.bone_aabb('arm');");
        assertEquals(-4, viewer.number("v.b.min.x"));
        assertEquals(-5, viewer.number("v.b.min.y"));
        assertEquals(-3, viewer.number("v.b.min.z"));
        assertEquals(1, viewer.number("v.b.max.x"));
        assertEquals(1, viewer.number("v.b.max.y"));
        assertEquals(1, viewer.number("v.b.max.z"));
    }

    @Test
    void collapsedAxesHaveAZeroScaleAndUndefinedAngles() {
        var viewer = new Viewer(GEOMETRY, 0);
        viewer.animate("""
                {"loop":true,"bones":{"base":{"scale":[0,1,1]}}}
                """);
        viewer.draw(0, 0, Map.of());
        viewer.number("v.p=q.bone_orientation_trs('base');");
        assertEquals(0, viewer.number("v.p.s.x"));
        assertEquals(1, viewer.number("v.p.s.y"));
        assertEquals(1, viewer.number("v.p.s.z"));
        assertEquals(Value.of(Float.NaN).getAsNumber(), viewer.number("v.p.r.x"));
    }

    @Test
    void boneKeysFoldOnlyAsciiAndLocatorNamesKeepTheirSpelling() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                 "description":{"identifier":"geometry.actor","texture_width":32,"texture_height":32},
                 "bones":[{"name":"NÖde","pivot":[1,1,1],"locators":{"SpOt":[6,3,1]}},
                          {"name":"Nöde","pivot":[2,2,2]}]}]}
                """, 0);
        viewer.draw(0, 0, Map.of());
        assertEquals(1, viewer.number("t.p=q.bone_origin('nÖde');return t.p.x;"));
        assertEquals(2, viewer.number("t.p=q.bone_origin('nöde');return t.p.x;"));
        assertEquals(0, viewer.number("t.p=q.bone_origin('NÖde');return t.p.x;"));
        assertEquals(5, viewer.number("q.get_locator_offset('SpOt',0)"));
        assertEquals(2, viewer.number("q.get_root_locator_offset('SpOt',1)"));
        assertEquals(0, viewer.number("q.get_locator_offset('spot',0)"));
    }
}
