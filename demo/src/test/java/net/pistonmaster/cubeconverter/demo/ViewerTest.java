package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewerTest {
    @Test
    void samplingUsesLiveQueriesAndKeepsTheOriginalExport() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[2,0,0],"cubes":[{"origin":[1,0,0],"size":[2,2,2],"uv":[0,0]}]}]
                }]}
                """, 0);
        String original = viewer.exportGeometry("geometry.test");
        viewer.animate("""
                {"bones":{"arm":{"position":[0,"q.anim_time * q.ground_speed",0],"scale":2}}}
                """);
        var pose = viewer.draw(1, 3, Map.of()).poses().get("geometry.test")[0];
        assertEquals(-2, pose[12]);
        assertEquals(3, pose[13]);
        var next = viewer.draw(2, 4, Map.of()).poses().get("geometry.test")[0];
        assertEquals(8, next[13]);
        assertEquals(original, viewer.exportGeometry("geometry.test"));
    }

    @Test
    void splineControlsFoldStaticScriptsWithoutExecutingDynamicOnes() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm"}]}]}
                """, 0);
        viewer.animate("""
                {"animation_length":2,"bones":{"arm":{
                  "scale":{"0":{"post":[0.25,1,1],"lerp_mode":"catmullrom"},
                           "1":["math.sin(30)+0.25",1,1],"2":[0.25,1,1]},
                  "position":{"0":{"post":[0,0,0],"lerp_mode":"catmullrom"},
                              "1":[0,"v.effect=1; return 4;",0],"2":[0,0,0]}
                }}}
                """);
        var pose = viewer.draw(.5F, 0, Map.of()).poses().get("geometry.test")[0];
        assertEquals(.5625F, pose[0]);
        assertEquals(0, pose[13]);
        assertEquals(0, viewer.number("v.effect ?? 0"));
    }

    @Test
    void proceduralWalkUsesDistanceAndRotatesTheArmOutward() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[5,0,0],"cubes":[{"origin":[5,-2,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
        assertEquals(4, viewer.animate("""
                {"loop":true,"anim_time_update":"query.modified_distance_moved",
                 "bones":{"arm":{"rotation":[0,0,"-30 * query.anim_time"]}}}
                """));
        var pose = viewer.draw(1, 3, Map.of()).poses().get("geometry.test")[0];
        // The hand starts two units below the pivot and ends two units to its right.
        float handX = 5 * pose[0] - 2 * pose[4] + pose[12];
        assertEquals(7, handX, 0.001f);
    }

    @Test
    void aDependentPackOverridesItsBaseEvenWhenSelectedFirst() {
        String visible = Viewer.visible("""
                [{"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                  "dependencies":[{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}]},
                  "paths":["skin.png"]},
                 {"manifest":{"header":{"uuid":"00000000-0000-0000-0000-000000000002","version":[1,0,0]}},
                  "paths":["skin.png","model.json"]}]
                """);
        assertEquals(JsonParser.parseString("[[1,\"model.json\",\"model.json\"],[0,\"skin.png\",\"skin.png\"]]"), JsonParser.parseString(visible));
    }

    private Viewer actorViewer() {
        return new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"arm","pivot":[0,0,0],"cubes":[{"origin":[0,0,0],"size":[1,2,1],"uv":[0,0]}]}]
                }]}
                """, 0);
    }

    private float height(Viewer viewer, float time, Map<String, Float> inputs) {
        return viewer.draw(time, 1, inputs).poses().get("geometry.test")[0][13];
    }

    @Test
    void explicitUniformScaleSkipsAxisExpressionsEvenAtUnitScale() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "scripts":{"pre_animation":["v.axis=0;"],"scale":"q.is_sneaking ? 0.5 : 1",
                   "scaleX":"v.axis=1;return 3;","scaley":2,"scaleZ":4}}}}}
                """);
        for (float sneak : new float[]{0, 1}) {
            var matrix = viewer.draw(0, 0, Map.of("is_sneaking", sneak)).poses().get("geometry.test")[0];
            float expected = sneak == 0 ? 1 : .5f;
            assertEquals(expected, matrix[0]);
            assertEquals(expected, matrix[5]);
            assertEquals(expected, matrix[10]);
            assertEquals(0, viewer.number("v.axis"));
        }
    }

    @Test
    void scaleReadsPreAnimationThenEvaluatesZyxBeforeTheAnimationTracks() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "animations":{"move":"animation.move"},"scripts":{"pre_animation":["v.n=1;"],
                   "scaleX":"v.n=v.n+1;return v.n;","scaley":"v.n=v.n+1;return v.n;",
                   "scaleZ":"v.n=v.n+1;return v.n;","animate":["move"]}}}},
                 "clips":{"animation.move":{"loop":true,"bones":{"arm":{"position":[0,"v.n",0]}}}}}
                """);
        var matrix = viewer.draw(0, 0, Map.of()).poses().get("geometry.test")[0];
        assertEquals(4, matrix[0]);
        assertEquals(3, matrix[5]);
        assertEquals(2, matrix[10]);
        assertEquals(12, matrix[13]);
    }

    @Test
    void controllerEntryAndExitKeepBranchesAndTemporariesTogether() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","pose":"animation.pose"},
                  "scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0"},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"on_entry":["v.height=1;"],"on_exit":["1 ? (","v.height=3;","v.other=1;",");"],
                     "transitions":[{"next":"q.is_attacking"}],"animations":["pose"]},
                   "next":{"on_entry":["t.base=v.height;","1 ? {","v.height=t.base+2;","};"],"animations":["pose"]}}}},
                 "clips":{"animation.pose":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}}}}
                """);
        assertEquals(1, height(viewer, 0, Map.of("is_attacking", 0f)));
        assertEquals(5, height(viewer, 1, Map.of("is_attacking", 1f)));
    }

    @Test
    void stateTimeAdvancesThroughTheTransitionAndClearsOutsideTheController() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","pose":"animation.pose"},
                  "scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.21.0"},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"transitions":[{"next":"q.state_time>=0.5"}],"on_exit":["v.left=q.state_time;"]},
                   "next":{"on_entry":["v.enter=q.state_time; v.start=q.anim_time;"],"animations":["pose"]}}}},
                 "clips":{"animation.pose":{"loop":true,"bones":{"arm":{"position":[0,"q.state_time","v.frame=q.anim_time; return 0;"]}}}}}
                """);
        assertEquals(0, height(viewer, 0, Map.of()));
        assertEquals(0, height(viewer, .25F, Map.of()));
        assertEquals(.5F, height(viewer, .5F, Map.of()));
        assertEquals(.5F, viewer.number("v.left"));
        assertEquals(.5F, viewer.number("v.enter"));
        assertEquals(0, viewer.number("v.start"));
        assertEquals(.25F, viewer.number("v.frame"));
        assertEquals(.25F, height(viewer, .75F, Map.of()));
        assertEquals(0, viewer.number("q.state_time"));
        assertEquals(0, viewer.number("q.all_animations_finished"));
    }

    @Test
    void aNestedControllerReportsCompletionAndClearsItsQueriesBeforeTheNextClip() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child",
                    "once":"animation.once","pose":"animation.pose"},"scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0","controller.animation.child":"1.10.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":["child","pose"],
                     "transitions":[{"next":"q.any_animation_finished"}]},"next":{"on_entry":["v.height=5;"],"animations":["pose"]}}},
                   "controller.animation.child":{"states":{"default":{"animations":["once"]}}}},
                 "clips":{"animation.once":{"animation_length":0.25},
                          "animation.pose":{"loop":true,"bones":{"arm":{"position":[0,"(v.height??0)+q.state_time",0]}}}}}
                """);
        assertEquals(0, height(viewer, 0, Map.of()));
        assertEquals(0, height(viewer, .25F, Map.of()));
        assertEquals(5.5F, height(viewer, .5F, Map.of()));
        assertEquals(0, height(viewer, 0, Map.of()));
    }

    @Test
    void aControllerWithoutVersionMetadataUsesImmediateEntryAndSkipsNegativeWeights() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","pose":"animation.pose"},
                  "scripts":{"animate":["root"]}}}},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"transitions":[{"next":"1"}]},"next":{"animations":["pose",{"pose":"-1"}]}}}},
                 "clips":{"animation.pose":{"loop":true,"bones":{"arm":{"position":[0,3,0]}}}}}
                """);
        assertEquals(3, height(viewer, 0, Map.of()));
    }

    @Test
    void reenteringAParentRestartsTheSelectedChildStateWithoutRepeatingEntry() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child",
                    "pose":"animation.pose"},"scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0","controller.animation.child":"1.10.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":["child"],
                     "transitions":[{"hidden":"q.is_sneaking"}]},"hidden":{"transitions":[{"default":"!q.is_sneaking"}]}}},
                   "controller.animation.child":{"states":{"default":{"transitions":[{"playing":"q.is_attacking"}]},
                     "playing":{"on_entry":["v.n=(v.n??0)+1;"],"animations":["pose"]}}}},
                 "clips":{"animation.pose":{"loop":true,"bones":{"arm":{"position":[0,"v.n",0]}}}}}
                """);
        assertEquals(1, height(viewer, 0, Map.of("is_attacking", 1f)));
        assertEquals(0, height(viewer, .5F, Map.of("is_sneaking", 1f)));
        assertEquals(1, height(viewer, 1, Map.of("is_sneaking", 0f, "is_attacking", 0f)));
    }

    @Test
    void unresolvedAliasesAndMissingClipsDoNotKeepAStateActive() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","lost":"animation.missing"},"scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.21.0"},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"animations":[{"unknown":"v.a=1;return 1;"},{"lost":"v.b=1;return 1;"}],"transitions":[{"next":"q.all_animations_finished"}]},
                   "next":{"on_entry":["v.done=1;"]}}}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(0, viewer.number("(v.a??0)+(v.b??0)"));
        viewer.draw(.25F, 0, Map.of());
        assertEquals(1, viewer.number("v.done"));
    }

    @Test
    void weightsAndTransitionsReadTheLastSampledClipClock() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","a":"animation.a","b":"animation.b"},
                  "scripts":{"pre_animation":["v.prior=q.anim_time;"],"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.21.0"},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"animations":[{"a":"v.a=q.anim_time;return 1;"},{"b":"v.b=q.anim_time;return 1;"}],
                     "transitions":[{"next":"q.anim_time==0.75 && q.state_time>=1"}],
                     "on_exit":["v.left=q.anim_time;"]},
                   "next":{"on_entry":["v.enter=q.anim_time;"],"animations":["b","a"]}}}},
                 "clips":{"animation.a":{"animation_length":2,"anim_time_update":"0.25"},
                          "animation.b":{"animation_length":2,"anim_time_update":"0.75"}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(0, viewer.number("v.a"));
        assertEquals(.25F, viewer.number("v.b"));
        viewer.draw(.5F, 0, Map.of());
        assertEquals(.75F, viewer.number("v.a"));
        assertEquals(.25F, viewer.number("v.b"));
        viewer.draw(1, 0, Map.of());
        assertEquals(.75F, viewer.number("v.left"));
        assertEquals(.75F, viewer.number("v.enter"));
        assertEquals(.25F, viewer.number("q.anim_time"));
        viewer.draw(1.25F, 0, Map.of());
        assertEquals(.25F, viewer.number("v.prior"));
        viewer.draw(0, 0, Map.of());
        assertEquals(0, viewer.number("v.prior"));
    }

    @Test
    void onlyAnActiveControllerReadsItsWeightAgainBeforeSamplingChildren() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","a":"animation.a","b":"animation.b"},
                  "scripts":{"pre_animation":["v.x=0;"],"animate":[
                    {"a":"v.x=v.x*10+1;return 1;"},{"root":"v.x=v.x*10+3;return q.is_sneaking;"}]}}}},
                 "versions":{"controller.animation.root":"1.21.0"},
                 "controllers":{"controller.animation.root":{"states":{"default":{"animations":["b"]}}}},
                 "clips":{"animation.a":{"loop":true,"bones":{"arm":{"position":[0,"v.x=v.x*10+2;return 1;",0]}}},
                          "animation.b":{"loop":true,"bones":{"arm":{"position":[0,"v.x=v.x*10+4;return 2;",0]}}}}}
                """);
        assertEquals(1, height(viewer, 0, Map.of("is_sneaking", 0f)));
        assertEquals(123, viewer.number("v.x"));
        assertEquals(3, height(viewer, 1, Map.of("is_sneaking", 1f)));
        assertEquals(12334, viewer.number("v.x"));
    }

    @Test
    void nestedControllerCombinesOuterWeightWithTheWeightReadAfterItsTransition() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child","a":"animation.a"},
                  "scripts":{"pre_animation":["v.w=0.25;"],"animate":[{"root":"0.5"}]}}}},
                 "versions":{"controller.animation.root":"1.21.0","controller.animation.child":"1.21.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":[{"child":"v.w"}]}}},
                   "controller.animation.child":{"states":{
                     "default":{"transitions":[{"done":"v.w=q.is_sneaking;return 0;"}],"animations":["a"]},
                     "done":{}}}},
                 "clips":{"animation.a":{"loop":true,"bones":{"arm":{"position":[0,8,0]}}}}}
                """);
        assertEquals(.125f, height(viewer, 0, Map.of()));
        assertEquals(.5f, height(viewer, 1, Map.of("is_sneaking", 1f)));
        assertEquals(0, height(viewer, 2, Map.of("is_sneaking", 0f)));
    }

    @Test
    void aCrossfadeSamplesBothStatesWithTheirOwnLiveControllerWeight() {
        for (boolean shortest : new boolean[]{false, true}) {
            var viewer = actorViewer();
            viewer.actor("""
                    {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                      "animations":{"root":"controller.animation.root","a":"animation.a","b":"animation.b"},
                      "scripts":{"pre_animation":["v.n=0;"],"animate":[{"root":"v.n=v.n+1;return v.n==1?0.25:(v.n==2?0.5:1);"}]}}}},
                     "versions":{"controller.animation.root":"1.21.0"},
                     "controllers":{"controller.animation.root":{"states":{
                       "default":{"animations":["a"],"blend_transition":{"0":0.5},"blend_via_shortest_path":%s,
                         "transitions":[{"next":1}]},"next":{"animations":["b"]}}}},
                     "clips":{"animation.a":{"loop":true,"bones":{"arm":{"position":[0,8,0]}}},
                              "animation.b":{"loop":true,"bones":{"arm":{"position":[0,16,0]}}}}}
                    """.formatted(shortest));
            assertEquals(1, height(viewer, 0, Map.of()));
            assertEquals(10, height(viewer, 1, Map.of()));
            assertEquals(3, viewer.number("v.n"));
        }
    }

    @Test
    void aWeightedOverrideReplacesTheEarlierTrackBeforeScalingItsContribution() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","a":"animation.a","b":"animation.b"},
                  "scripts":{"animate":["a",{"root":"0.5"}]}}}},
                 "controllers":{"controller.animation.root":{"states":{"default":{"animations":["b"]}}}},
                 "clips":{"animation.a":{"loop":true,"bones":{"arm":{"position":[0,8,0]}}},
                          "animation.b":{"loop":true,"override_previous_animation":true,
                            "bones":{"arm":{"position":[0,4,0]}}}}}
                """);
        assertEquals(1, height(viewer, 0, Map.of()));
    }

    @Test
    void aConstantBlendKeepsBothClipsActivePastTheLastKey() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","a":"animation.a","b":"animation.b"},
                  "scripts":{"animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.21.0"},
                 "controllers":{"controller.animation.root":{"states":{
                   "default":{"animations":["a"],"blend_transition":{"0":0.5},"transitions":[{"next":1}]},
                   "next":{"animations":["b"]}}}},
                 "clips":{"animation.a":{"loop":true,"bones":{"arm":{"position":[0,"q.anim_time",0]}}},
                          "animation.b":{"loop":true,"bones":{"arm":{"position":[0,3,0]}}}}}
                """);
        assertEquals(0, height(viewer, 0, Map.of()));
        assertEquals(2, height(viewer, 1, Map.of()));
        assertEquals(2.5F, height(viewer, 2, Map.of()));
    }

    @Test
    void nestedControllersBlendChildPosesAndResetScriptsOnRewind() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"root":"controller.animation.root","child":"controller.animation.child",
                    "idle":"animation.idle","hit":"animation.hit"},
                  "scripts":{"initialize":["v.base = 2;"],"pre_animation":["v.height = v.base + q.is_swimming;"],
                    "animate":["root"]}}}},
                 "versions":{"controller.animation.root":"1.10.0","controller.animation.child":"1.10.0"},
                 "controllers":{
                   "controller.animation.root":{"states":{"default":{"animations":[{"child":"0.5"}]}}},
                   "controller.animation.child":{"states":{
                     "default":{"animations":["idle"],"blend_transition":1,"transitions":[{"attack":"q.is_attacking"}]},
                     "attack":{"on_entry":["v.base = 10;"],"animations":["hit"]}}}},
                 "clips":{"animation.idle":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}},
                          "animation.hit":{"loop":true,"bones":{"arm":{"position":[0,"8 + q.anim_time",0]}}}}}
                """);
        var idle = Map.of("is_swimming", 1f, "is_attacking", 0f);
        assertEquals(.75f, height(viewer, 0, idle));
        assertEquals(2.875f, height(viewer, .5f, Map.of("is_attacking", 1f)));
        assertEquals(2.25f, height(viewer, 1, idle));
        assertEquals(.75f, height(viewer, 0, idle));
    }

    @Test
    void attachableScriptsControlClipWeightAndChargeInsteadOfElapsedTime() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:item",
                  "animations":{"use":"animation.use"},"scripts":{
                  "pre_animation":["v.charge_amount = q.main_hand_item_use_duration * 2;"],
                  "animate":[{"use":"q.is_using_item"}]}}}},
                 "versions":{},"controllers":{},"clips":{"animation.use":{"loop":true,
                   "bones":{"arm":{"position":[0,"v.charge_amount",0]}}}}}
                """);
        assertEquals(0, height(viewer, 1, Map.of()));
        assertEquals(6, height(viewer, 1, Map.of("is_using_item", 1f, "main_hand_item_use_duration", 3f)));
    }

    @Test
    void rejectControllerCyclesBeforeSampling() {
        var viewer = actorViewer();
        assertThrows(IllegalArgumentException.class, () -> viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "animations":{"self":"controller.animation.self"},"scripts":{"animate":["self"]}}}},
                 "versions":{},"controllers":{"controller.animation.self":{"states":{"default":{"animations":["self"]}}}},
                 "clips":{}}
                """));
    }

    private Viewer renderedActor(String scale, String condition, String controller) {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "geometry":{"default":"geometry.test"},"textures":{"first":"skin","second":"armor"},
                 "materials":{"default":"glow"},"render_controllers":[{"controller.render.test":"%s"}],
                 "animations":{"move":"animation.move"},"scripts":{"pre_animation":["v.n=0;v.pose=0;"],
                  "scale":"%s","animate":["move"]}}}},
                 "clips":{"animation.move":{"loop":true,"bones":{"arm":{
                   "position":[0,"v.pose=1;v.n=v.n*10+4;return v.n;",0]}}}},
                 "render_controllers":{"controller.render.test":{%s}}}
                """.formatted(condition, scale, controller));
        return viewer;
    }

    @Test
    void geometryAndRenderConditionsShareThePreAnimationValuesWithEachOther() {
        var viewer = renderedActor("v.n=1;return 1;", "v.n=v.n*10+2;return v.pose==0;", """
                "geometry":"v.n=v.n*10+3;return v.pose ? Geometry.missing : Geometry.default;",
                "textures":["v.pose ? Texture.second : Texture.first"]
                """);
        var frame = viewer.draw(0, 0, Map.of());
        assertEquals(1234, frame.poses().get("geometry.test")[0][13]);
        assertEquals("geometry.test", frame.layers().getFirst().geometry());
        assertEquals(List.of("armor"), frame.layers().getFirst().textures());
    }

    @Test
    void simpleTextureSelectorsSeeThePreAnimationValueWhileVisibilitySeesTheNewPose() {
        for (String scale : List.of("1", "return 1;", "v.pose==0", "v.pose>=0", "'='=='='")) {
            var viewer = renderedActor(scale, "1", """
                    "geometry":"Geometry.default","textures":["Array.skin[v.pose]"],
                    "arrays":{"textures":{"Array.skin":["Texture.first","Texture.second"]}},
                    "part_visibility":[{"arm":"!v.pose"}]
                    """);
            var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
            assertEquals(List.of("skin"), layer.textures(), scale);
            assertEquals(List.of("arm"), layer.hidden(), scale);
        }
    }

    @Test
    void assignmentsInRenderSelectorsDelayTextureChoiceEvenWhenTheBranchIsSkipped() {
        for (String scale : List.of("v.other=1;return 1;", "t.other=0;return 1;", "0?{v.other=1;};return 1;")) {
            var viewer = renderedActor(scale, "1", """
                    "geometry":"Geometry.default","textures":["v.pose?Texture.second:Texture.first"]
                    """);
            assertEquals(List.of("armor"), viewer.draw(0, 0, Map.of()).layers().getFirst().textures(), scale);
        }
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default","textures":["v.pose?Texture.second:Texture.first"],
                "materials":[{"*":"v.other=1;return Material.default;"}]
                """);
        assertEquals(List.of("armor"), viewer.draw(0, 0, Map.of()).layers().getFirst().textures());
    }

    @Test
    void foldedFalseSelectorsDoNotDelayAnotherLayersTextureLookup() {
        for (String gate : List.of("0.0", "false", "math.abs(0)", "v.pose-v.pose", "1==0", "v.pose==2", "return 0;")) {
            var viewer = actorViewer();
            viewer.actor("""
                    {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                     "geometry":{"default":"geometry.test"},"textures":{"first":"skin","second":"armor"},
                     "render_controllers":["controller.render.main",{"controller.render.extra":"%s"}],
                     "animations":{"move":"animation.move"},"scripts":{"pre_animation":["v.pose=0;"],"animate":["move"]}}}},
                     "clips":{"animation.move":{"loop":true,"bones":{"arm":{"position":[0,"v.pose=1;return 0;",0]}}}},
                     "render_controllers":{
                      "controller.render.main":{"geometry":"Geometry.default","textures":["v.pose?Texture.second:Texture.first"]},
                      "controller.render.extra":{"geometry":"Geometry.default","textures":["v.side=1;return Texture.second;"]}}}
                    """.formatted(gate));
            var layers = viewer.draw(0, 0, Map.of()).layers();
            assertEquals(1, layers.size(), gate);
            boolean dynamic = gate.equals("v.pose==2") || gate.equals("return 0;");
            assertEquals(List.of(dynamic ? "armor" : "skin"), layers.getFirst().textures(), gate);
            assertEquals(0, viewer.number("v.side??0"));
        }
    }

    @Test
    void aFailedRenderExpressionDoesNotRestartTheActorClock() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "geometry":{"default":"geometry.test"},"textures":{"first":"skin"},
                 "animations":{"move":"animation.move"},"scripts":{"animate":["move"]},
                 "render_controllers":[{"controller.render.test":"q.is_sneaking"}]}}},
                 "clips":{"animation.move":{"loop":true,"animation_length":10,
                   "bones":{"arm":{"position":[0,"q.anim_time",0]}}}},
                 "render_controllers":{"controller.render.test":{"geometry":"Geometry.default",
                   "textures":["Texture.first"],"light_color_multiplier":"q.health +"}}}
                """);
        assertEquals(0, height(viewer, 0, Map.of("is_sneaking", 0F)));
        assertThrows(UncheckedIOException.class, () -> height(viewer, 1, Map.of("is_sneaking", 1F)));
        assertEquals(2, height(viewer, 2, Map.of("is_sneaking", 0F)));
    }

    @Test
    void aFailedAnimationStillRestartsPlayback() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "animations":{"move":"animation.move"},"scripts":{"initialize":["v.starts=(v.starts??0)+1;"],
                   "animate":[{"move":"q.is_sneaking"}]}}}},
                 "clips":{"animation.move":{"loop":true,"bones":{"arm":{"position":[0,"q.health +",0]}}}}}
                """);
        height(viewer, 0, Map.of("is_sneaking", 0F));
        assertThrows(UncheckedIOException.class, () -> height(viewer, 1, Map.of("is_sneaking", 1F)));
        height(viewer, 2, Map.of("is_sneaking", 0F));
        assertEquals(2, viewer.number("v.starts"));
    }

    @Test
    void skippedDrawsStillAdvanceTheActorOnce() {
        var viewer = renderedActor("1", "0", """
                "geometry":"Geometry.default","textures":["Texture.first"]
                """);
        var frame = viewer.draw(0, 0, Map.of());
        assertTrue(frame.layers().isEmpty());
        assertEquals(4, frame.poses().get("geometry.test")[0][13]);
    }

    @Test
    void deferredVisibilityReadsEachMatchingBoneButMaterialsRunOnlyOnce() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.arms"},
                 "bones":[{"name":"arm2"},{"name":"arm1"},{"name":"head"}]}]}
                """, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "geometry":{"default":"geometry.arms"},"textures":{"first":"skin"},
                 "materials":{"default":"glow"},"render_controllers":["controller.render.test"],
                 "scripts":{"pre_animation":["v.vis=0;v.mat=0;v.missing=0;"]}}}},
                 "render_controllers":{"controller.render.test":{
                  "geometry":"Geometry.default","textures":["Texture.first"],
                  "part_visibility":[{"arm*":"v.vis=v.vis+1;return v.vis==1;"},{"tail":"v.missing=1;return 0;"}],
                  "materials":[{"arm*":"v.mat=v.mat+1;return Material.default;"},
                               {"tail":"v.missing=1;return Material.default;"}]}}}
                """);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("arm2"), layer.hidden());
        assertEquals("glow", layer.materials().get("arm1"));
        assertEquals("glow", layer.materials().get("arm2"));
        assertEquals(2, viewer.number("v.vis"));
        assertEquals(1, viewer.number("v.mat"));
        assertEquals(0, viewer.number("v.missing"));
    }

    @Test
    void materialWritesFollowVisibleGroupsAcrossDrawsOfTheSameModel() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.actor"},"bones":[
                  {"name":"body"},{"name":"bounds"},{"name":"fixed"},{"name":"marker"},{"name":"posed"}]}]}
                """, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:ordered",
                  "geometry":{"default":"geometry.actor"},"textures":{"first":"skin"},
                  "materials":{"base":"base","glow":"glow"},
                  "render_controllers":["controller.render.first","controller.render.second"],
                  "scripts":{"pre_animation":["v.calls=0;v.hidden=0;"]}}}},
                 "render_controllers":{
                  "controller.render.first":{"geometry":"Geometry.default","textures":["Texture.first"],
                    "materials":[{"*":"v.calls=v.calls+1;return v.calls==1?Material.base:Material.glow;"}]},
                  "controller.render.second":{"geometry":"Geometry.default","textures":["Texture.first"],
                    "part_visibility":[{"body":"1"},{"bounds":"1"},{"fixed":"v.test=1;return 1;"},{"marker":"0"}],
                    "materials":[{"marker":"v.hidden=1;return Material.glow;"}]}}}
                """);
        var layers = viewer.draw(0, 0, Map.of()).layers();
        assertEquals(4, viewer.number("v.calls"));
        assertEquals(0, viewer.number("v.hidden"));
        assertEquals("base", layers.getFirst().materials().get("body"));
        assertEquals("base", layers.getFirst().materials().get("bounds"));
        assertEquals("glow", layers.getFirst().materials().get("posed"));
        assertEquals(List.of("marker"), layers.getLast().hidden());
    }

    @Test
    void equivalentVisibilityAndMaterialExpressionsShareOneSample() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.actor"},"bones":[
                  {"name":"body"},{"name":"bounds"},{"name":"fixed"},{"name":"marker"},{"name":"posed"},
                  {"name":"tail"},{"name":"head"},{"name":"left"},{"name":"right"}]}]}
                """, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:ordered",
                  "geometry":{"default":"geometry.actor"},"textures":{"first":"skin"},
                  "materials":{"base":"base"},"render_controllers":["controller.render.test"],
                  "scripts":{"pre_animation":["v.calls=0;"]}}}},
                 "render_controllers":{"controller.render.test":{
                    "geometry":"Geometry.default","textures":["Texture.first"],
                    "part_visibility":[{"body":"1"},{"bounds":"1.0"},{"fixed":"true"},{"tail":"math.abs(1)"},{"head":"(1)"},
                      {"left":"v.name='Hi';return 1;"},{"right":"v.name='HI';return 1;"},
                      {"marker":"v.check=0;return 1;"},{"posed":"v.CHECK=0;return 1;"}],
                    "materials":[{"*":"v.calls=v.calls+1;return Material.base;"},
                      {"bounds":"v.calls=v.calls+1;return Material.base;"}]}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(4, viewer.number("v.calls"));
    }

    @Test
    void overriddenRenderScriptsCannotChangeTheActorOrTheWinningRule() {
        var viewer = renderedActor("v.draws=0;return 1;", "1", """
                "geometry":"Geometry.default","textures":["Texture.first"],
                "part_visibility":[{"arm":"v.draws=v.draws+1;return 1;"},{"*":"v.draws==0"}],
                "materials":[{"arm":"v.draws=v.draws+1;return Material.default;"},
                             {"*":"v.draws==0?Material.default:Material.missing"}]
                """);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertTrue(layer.hidden().isEmpty());
        assertEquals("glow", layer.materials().get("arm"));
        assertEquals(0, viewer.number("v.draws"));
    }

    @Test
    void forwardParentsAffectVisibilityTraversalWithoutRepeatingMaterialAssignments() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.actor"},"bones":[
                 {"name":"d"},{"name":"e","parent":"b"},{"name":"a","parent":"d"},
                 {"name":"c","parent":"d"},{"name":"b"}]}]}
                """, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:ordered",
                 "geometry":{"default":"geometry.actor"},"textures":{"first":"skin"},
                 "materials":{"default":"glow"},"render_controllers":["controller.render.test"],
                 "scripts":{"pre_animation":["v.vis=0;v.mat=0;"]}}}},
                 "render_controllers":{"controller.render.test":{
                  "geometry":"Geometry.default","textures":["Texture.first"],
                  "part_visibility":[{"a":"v.vis=v.vis*10+1;return 1;"},{"b":"v.vis=v.vis*10+2;return 1;"},
                                     {"c":"v.vis=v.vis*10+3;return 1;"},{"d":"v.vis=v.vis*10+4;return 1;"},
                                     {"e":"v.vis=v.vis*10+5;return 1;"}],
                  "materials":[{"a":"v.mat=v.mat*10+1;return Material.default;"},
                               {"b":"v.mat=v.mat*10+2;return Material.default;"},
                               {"c":"v.mat=v.mat*10+3;return Material.default;"},
                               {"d":"v.mat=v.mat*10+4;return Material.default;"},
                               {"e":"v.mat=v.mat*10+5;return Material.default;"}]}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(25431, viewer.number("v.vis"));
        assertEquals(12534, viewer.number("v.mat"));
    }

    @Test
    void visibilityAttachesChildrenOnlyAfterTheirForwardParentJoinsTheTree() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.actor"},"bones":[
                  {"name":"body","parent":"fixed"},{"name":"marker"},{"name":"posed","parent":"fixed"},
                  {"name":"fixed","parent":"marker"},{"name":"bounds","parent":"fixed"}]}]}
                """, 0);
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:ordered",
                  "geometry":{"default":"geometry.actor"},"textures":{"first":"skin"},
                  "render_controllers":["controller.render.test"],"scripts":{"scale":"v.order=0;return 1;"}}}},
                 "render_controllers":{"controller.render.test":{
                  "geometry":"Geometry.default","textures":["Texture.first"],
                  "part_visibility":[{"body":"v.order=v.order*10+1;return 1;"},
                    {"bounds":"v.order=v.order*10+2;return 1;"},{"posed":"v.order=v.order*10+3;return 1;"}]}}}
                """);
        viewer.draw(0, 0, Map.of());
        assertEquals(213, viewer.number("v.order"));
    }

    @Test
    void readOnlyTexturesLetAllLayersResolveLightBeforeUvAndVisibility() {
        for (boolean deferred : List.of(false, true)) {
            var viewer = new Viewer("""
                    {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},"bones":[{"name":"arm"}]}]}
                    """, 0);
            viewer.actor("""
                    {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:ordered",
                      "geometry":{"default":"geometry.test"},"textures":{"first":"skin"},
                      "render_controllers":["controller.render.first","controller.render.second"],
                      "scripts":{"pre_animation":["v.order=0;"],"scale":"%s"}}}},
                     "render_controllers":{
                      "controller.render.first":{"geometry":"Geometry.default","textures":["Texture.first"],
                        "uv_anim":{"offset":["v.order=v.order*10+1;return 0;",0],"scale":[1,1]},
                        "overlay_color":{"r":"v.order=v.order*10+5;return 0;","g":0,"b":0,"a":0},
                        "part_visibility":[{"arm":"v.order=v.order*10+2;return 1;"}]},
                      "controller.render.second":{"geometry":"Geometry.default","textures":["Texture.first"],
                        "light_color_multiplier":"v.order=v.order*10+3;return 1;",
                        "uv_anim":{"offset":["v.order=v.order*10+4;return 0;",0],"scale":[1,1]}}}}
                    """.formatted(deferred ? "v.write=0;return 1;" : "1"));
            assertEquals(2, viewer.draw(0, 0, Map.of()).layers().size());
            assertEquals(deferred ? 15234 : 31542, viewer.number("v.order"));
        }
    }

    @Test
    void arraySlotsDoNotRunScriptsOrExpandOtherArraysBeforeTheIndexIsRead() {
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default","textures":["Array.skin[v.pose]"],
                "arrays":{"textures":{"Array.other":["Texture.first","Texture.first","Texture.first"],
                           "Array.skin":["Array.other","(Texture.second)","v.side=1;return Texture.first;"]}}
                """);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("armor"), layer.textures());
        assertEquals(0, viewer.number("v.side??0"));
    }

    @Test
    void eagerVisibilityReadsEveryRuleOnceWithoutABoneMatch() {
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default","textures":["Texture.first"],
                "part_visibility":[{"missing":"v.count=(v.count??0)+1;return 1;"}]
                """);
        assertTrue(viewer.draw(0, 0, Map.of()).layers().getFirst().hidden().isEmpty());
        assertEquals(1, viewer.number("v.count"));
    }

    @Test
    void damageAndFireTintExpressionsRunOnlyWhileTheEffectIsActive() {
        var viewer = renderedActor("v.effects=0;return 1;", "1", """
                "geometry":"Geometry.default","textures":["v.effects ? Texture.second : Texture.first"],
                "is_hurt_color":{"r":"v.effects=1;return 0.75;"},
                "on_fire_color":{"a":"v.effects=1;return 0.5;"}
                """);
        var calm = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("skin"), calm.textures());
        assertTrue(calm.colors().isEmpty());
        var hurt = viewer.draw(1, 0, Map.of("is_hurt", 1F)).layers().getFirst();
        assertEquals(.75F, hurt.colors().get("is_hurt_color").red());
        assertFalse(hurt.colors().containsKey("on_fire_color"));
        var burning = viewer.draw(2, 0, Map.of("is_hurt", 0F, "is_on_fire", 1F)).layers().getFirst();
        assertEquals(.5F, burning.colors().get("on_fire_color").alpha());
        assertFalse(burning.colors().containsKey("is_hurt_color"));
    }

    @Test
    void readOnlySelectionSkipsBaseColorWritesButStillSamplesTheOverlay() {
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default","textures":["Texture.first"],
                "color":{"r":"v.writes=1;return 0;"},
                "overlay_color":{"g":"v.overlay=(v.overlay??0)+1;return 0.25;"}
                """);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(.25F, layer.colors().get("overlay_color").green());
        assertEquals(1, viewer.number("v.overlay"));
        assertEquals(0, viewer.number("v.writes??0"));
    }

    @Test
    void deferredSelectionSeesTwoCompleteColorSamplesAfterTheOverlay() {
        var viewer = renderedActor("v.step=0;return 1;", "1", """
                "geometry":"Geometry.default",
                "color":{"r":"v.step=v.step*10+2;return 1;","a":"v.step=v.step*10+3;return 1;"},
                "overlay_color":{"b":"v.step=v.step*10+1;return 0.5;"},
                "textures":["v.step==12323 ? Texture.second : Texture.first"]
                """);
        assertEquals(List.of("armor"), viewer.draw(0, 0, Map.of()).layers().getFirst().textures());
    }

    @Test
    void lightingUvTintTexturesVisibilityAndMaterialsRunInRenderOrder() {
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default","light_color_multiplier":"v.step=v.pose;return 1;",
                "uv_anim":{"offset":["v.step=v.step*10+2;return 0;",0],"scale":[1,1]},
                "color":{"r":"v.step=v.step*10+3;return 1;","g":1,"b":1,"a":1},
                "textures":["v.step=v.step*10+4;return (v.step==12334)?Texture.second:Texture.first;"],
                "part_visibility":[{"arm":"v.step=v.step*10+5;return 1;"}],
                "materials":[{"*":"v.step=v.step*10+6;return Material.default;"}]
                """);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("armor"), layer.textures());
        assertEquals(1233456, viewer.number("v.step"));
        assertEquals("glow", layer.materials().get("arm"));
    }

    @Test
    void renderExpressionsReadTheLastCompleteBoneMatrixUntilTheFrameEnds() {
        var viewer = renderedActor("1", "1", """
                "geometry":"Geometry.default",
                "textures":["v.mat=q.bone_orientation_trs('arm');return v.mat.t.y==4?Texture.second:Texture.first;"]
                """);
        assertEquals(List.of("skin"), viewer.draw(0, 0, Map.of()).layers().getFirst().textures());
        assertEquals(List.of("armor"), viewer.draw(1, 0, Map.of()).layers().getFirst().textures());
    }

    @Test
    void renderLayersFollowScriptedArraysVisibilityMaterialsAndUv() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "geometry":{"default":"geometry.test"},"textures":{"first":"skin","second":"armor"},
                  "materials":{"default":"glow"},"render_controllers":["controller.render.test"]}}},
                 "materials":[{"materials":{"base":{"defines":["EMISSIVE"]},"glow:base":{"+states":["Blending"]}}}],
                 "render_controllers":{"controller.render.test":{
                   "geometry":"Geometry.default","arrays":{"textures":{"Array.frames":["Texture.first","Texture.second"]}},
                   "textures":["Array.frames[query.variant]","Texture.first"],"materials":[{"*":"Material.default"}],
                   "part_visibility":[{"arm":"!q.is_sneaking"}],"uv_anim":{"offset":["q.life_time",0],"scale":[0.5,1]},
                   "color":{"r":"q.variant","a":0.5},"ignore_lighting":true,"light_color_multiplier":0.75}}}
                """);
        var frame = viewer.draw(.25f, 0, Map.of("variant", 1f, "is_sneaking", 1f));
        var layer = frame.layers().getFirst();
        assertEquals("geometry.test", layer.geometry());
        assertEquals(List.of("armor", "skin"), layer.textures());
        assertEquals("glow", layer.materials().get("arm"));
        assertEquals("arm", layer.hidden().getFirst());
        assertArrayEquals(new float[]{.25f, 0, .5f, 1}, layer.uv());
        assertEquals(.75f, layer.light());
        assertTrue(layer.unlit());
        assertEquals(.5f, layer.colors().get("color").alpha());
    }

    @Test
    void entityRelativeChildKeepsParentTranslationAndMovesItsLocator() throws Exception {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.test"},
                 "bones":[{"name":"root","pivot":[0,0,0]},{"name":"head","parent":"root","pivot":[2,0,0],
                 "locators":{"hat":{"offset":[2,1,0],"ignore_inherited_scale":true}}}]}]}
                """, 0);
        viewer.animate("""
                {"bones":{"root":{"rotation":[0,0,-90]},"head":{"relative_to":{"rotation":"entity"},"rotation":[0,0,0]}}}
                """);
        assertEquals(2, viewer.evaluate("q.get_default_bone_pivot('head', 0)", 0));
        var frame = viewer.draw(0, 0, Map.of());
        var hat = frame.locators().get("geometry.test").get("hat");
        assertEquals(0, hat[12], .001f);
        assertEquals(3, hat[13], .001f);
        assertEquals(1, hat[0], .001f);
    }

    @Test
    void proceduralTimelineUsesTheClipClockForBothEndsOfTheInterval() {
        var viewer = actorViewer();
        viewer.animate("""
                {"animation_length":2,"anim_time_update":"q.modified_distance_moved",
                 "sound_effects":{"1.0":{"effect":"step"}}}
                """);
        viewer.draw(0, 3, Map.of());
        assertEquals(1, viewer.draw(.4f, 3, Map.of()).effects().size());
        assertEquals(0, viewer.draw(.5f, 3, Map.of()).effects().size());
    }

    @Test
    void timelineAndLocatorEffectsFireOncePerCrossingAndRestartOnRewind() throws Exception {
        var viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"timeline":{"0.5":"v.hit = 7;"},
                 "sound_effects":{"0.5":{"effect":"click"}},
                 "particle_effects":{"0.5":{"effect":"spark","locator":"hand","pre_effect_script":"v.flash = 2;"}}}
                """);
        viewer.draw(0, 0, Map.of());
        var frame = viewer.draw(.6f, 0, Map.of());
        var effects = frame.effects();
        assertEquals(2, effects.size());
        assertEquals("click", effects.get(0).id());
        assertEquals("hand", effects.get(1).locator());
        assertEquals(9, viewer.evaluate("v.hit + v.flash", .6f));
        assertEquals(0, viewer.draw(.6f, 0, Map.of()).effects().size());
        viewer.draw(0, 0, Map.of());
        assertEquals(2, viewer.draw(.7f, 0, Map.of()).effects().size());
    }

    @Test
    void compatibleEntityInheritsAliasesAndGeometryAcrossPackFiles() {
        var result = JsonParser.parseString(Viewer.resolve("""
                {"actors":[[{"minecraft:client_entity":{"description":{"identifier":"demo:a","textures":{"skin":"base"}}}}],
                  [{"minecraft:client_entity":{"description":{"identifier":"demo:a","min_engine_version":"1.20.0",
                  "geometry":{"default":"geometry.child"}}}},
                  {"minecraft:client_entity":{"description":{"identifier":"demo:a","min_engine_version":"9.0.0",
                  "geometry":{"default":"geometry.future"}}}}]],
                 "files":[{"geometry.base":{"texturewidth":16,"textureheight":16,
                   "bones":[{"name":"body","pivot":[0,0,0]}]}},
                   {"geometry.child:geometry.base":{"bones":[{"name":"head","pivot":[0,1,0]}]}}]}
                """)).getAsJsonObject();
        var entity = result.getAsJsonArray("actors").get(0).getAsJsonObject()
                .getAsJsonObject("minecraft:client_entity").getAsJsonObject("description");
        assertEquals("base", entity.getAsJsonObject("textures").get("skin").getAsString());
        assertEquals("geometry.child", entity.getAsJsonObject("geometry").get("default").getAsString());
        assertEquals(2, result.getAsJsonObject("geometry").getAsJsonObject("geometry.child")
                .getAsJsonArray("minecraft:geometry").get(0).getAsJsonObject().getAsJsonArray("bones").size());
    }

    @Test
    void standaloneClipsRespectDelaysWeightAndLoopMode() {
        var viewer = actorViewer();
        assertEquals(2, viewer.animate("""
                {"animation_length":1,"start_delay":0.5,"loop_delay":0.5,"loop":true,
                 "blend_weight":0.25,"bones":{"arm":{"position":[0,8,0]}}}
                """));
        assertEquals(0, height(viewer, .1f, Map.of()));
        assertEquals(2, height(viewer, .75f, Map.of()));
        assertEquals(0, height(viewer, 1.75f, Map.of()));
        assertEquals(2, height(viewer, 2.1f, Map.of()));
        viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"bones":{"arm":{"position":[0,4,0]}}}
                """);
        assertEquals(0, height(viewer, 1.1f, Map.of()));
        viewer = actorViewer();
        viewer.animate("""
                {"animation_length":1,"loop":"hold_on_last_frame","bones":{"arm":{"position":[0,"q.anim_time",0]}}}
                """);
        assertEquals(1, height(viewer, 1.1f, Map.of()));
    }

    private static final String PART = """
            {"format_version":"1.12.0","minecraft:geometry":[{
              "description":{"identifier":"geometry.part","texture_width":16,"texture_height":16},
              "bones":[{"name":"arm","pivot":[3,0,0],"binding":"q.item_slot_to_bone_name(c.item_slot)",
              "cubes":[{"origin":[3,0,0],"size":[1,1,1],"uv":[0,0]}]}]}]}
            """;

    @Test
    void wildcardRulesReachCaseDistinctBonesInAComposedModel() {
        var viewer = new Viewer(PART.replace("\"arm\"", "\"Part.arm\""), 0);
        viewer.compose(PART, 0, "Part.arm");
        String actor = """
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:composed",
                  "geometry":{"default":"geometry.part"},"textures":{"first":"skin"},
                  "materials":{"base":"base"},"render_controllers":["controller.render.test"]}}},
                 "render_controllers":{"controller.render.test":{
                    "geometry":"Geometry.default","textures":["Texture.first"],
                    "part_visibility":[{"*":false}],"materials":[{"*":"Material.base"}]}}}
                """;
        viewer.actor(actor);
        var layer = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("Part.arm", "part.arm"), layer.hidden());
        assertEquals(Map.of("Part.arm", "base", "part.arm", "base"), layer.materials());

        viewer.actor(actor.replace("false", "\"v.mask=(v.mask??0)+1;return v.mask==1;\"")
                .replace("Material.base", "v.sample=1;return Material.base;"));
        var deferred = viewer.draw(0, 0, Map.of()).layers().getFirst();
        assertEquals(List.of("part.arm"), deferred.hidden());
    }

    @Test
    void authoredSlotBindingAndSharedAtlasCompositionKeepTheParentPose() {
        var item = new Viewer(PART, 0);
        assertEquals("rightitem", item.itemBone("slot.weapon.mainhand", false));
        assertEquals("leftitem", item.itemBone("slot.weapon.offhand", false));
        var viewer = actorViewer();
        viewer.compose(PART, 0, "arm");
        viewer.animate("""
                {"bones":{"arm":{"position":[0,5,0]}}}
                """);
        var poses = viewer.draw(0, 0, Map.of()).poses().get("geometry.test");
        assertEquals(5, poses[1][13]);
        assertEquals(2, JsonParser.parseString(viewer.exportGeometry("geometry.test"))
                .getAsJsonObject().getAsJsonArray("elements").size());
        assertThrows(IllegalArgumentException.class, () -> actorViewer().compose(
                PART.replace("16", "32"), 0, "arm"));
    }

    @Test
    void equipmentConditionsUseCurrentQueriesAndKeepAuthoredPriority() {
        var item = new Viewer(PART, 0);
        item.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:tool",
                 "item":{"demo:active":"q.is_using_item","demo:idle":"1"}}}}}
                """);
        assertEquals("demo:idle", item.draw(0, 0, Map.of()).item());
        var frame = item.draw(0, 0, Map.of("is_using_item", 1f));
        assertEquals("demo:active", frame.item());
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "held_item_scale":0.75,"held_item_ignores_lighting":true,
                 "scripts":{"hide_held_items":"q.is_sneaking"}}}}}
                """);
        var options = JsonParser.parseString(host.options()).getAsJsonObject();
        assertTrue(options.get("heldItemIgnoresLighting").getAsBoolean());
        assertEquals(.75f, options.get("heldItemScale").getAsFloat());
        host.equip("[]", "slot.weapon.offhand");
        var hidden = host.draw(0, 0, Map.of("is_sneaking", 1f));
        assertTrue(hidden.hideItem());
    }

    @Test
    void emptyHandsDoNotRunHeldItemScriptsDuringAnActorFrame() {
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "held_item_scale":"v.sized=1;return 0.5;",
                 "scripts":{"hide_held_items":"v.hidden=1;return 1;"}}}}}
                """);
        host.draw(0, 0, Map.of());
        assertEquals(0, host.number("v.sized??0"));
        assertEquals(0, host.number("v.hidden??0"));
        host.equip("[]", "slot.weapon.offhand");
        assertTrue(host.draw(0, 0, Map.of()).hideItem());
        assertEquals(0, host.number("v.sized??0"));
        assertEquals(1, host.number("v.hidden"));
    }

    @Test
    void theHolderRecalculatesItemScaleAfterPreAnimationEvenWhenPaused() {
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "held_item_scale":"v.scale","enable_attachables":false,
                 "scripts":{"pre_animation":["v.scale=q.is_sneaking ? 2 : 0.5;"]}}}}}
                """);
        host.equip("[]", "slot.weapon.mainhand");
        var initial = host.draw(0, 0, Map.of());
        assertFalse(initial.hideItem());
        assertEquals(.5f, initial.heldItemScale());
        assertEquals(2f, host.draw(0, 0, Map.of("is_sneaking", 1f)).heldItemScale());
        assertEquals(.5f, host.draw(0, 0, Map.of("is_sneaking", 0f)).heldItemScale());
    }

    @Test
    void geometryQueriesAndControllerBindingsFollowDifferentAliases() throws Exception {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "geometry":{"default":"geometry.test","alternate":"geometry.part"},
                 "queryable_geometry":"Geometry.alternate","textures":{"skin":"a","fur":"b"},
                 "render_controllers":["controller.render.test"]}}},
                 "render_controllers":{"controller.render.test":{
                   "arrays":{"geometries":{"Array.models":["Geometry.default","Geometry.alternate"]},
                             "textures":{"Array.skins":["Texture.skin","Texture.fur"]}},
                   "geometry":"Array.models[q.variant]","textures":["Array.skins[q.variant]"]}}}
                """);
        viewer.variant(PART, 0);
        assertEquals(3, viewer.evaluate("q.get_default_bone_pivot('arm',0)", 0));
        assertEquals(JsonParser.parseString("""
                {"geometry.test":["a"],"geometry.part":["b"]}
                """), JsonParser.parseString(viewer.bindings()));
    }

    @Test
    void parentSetupRunsOnTheHostBeforeAnimationAndClearsOnUnequip() {
        var host = actorViewer();
        host.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:host",
                 "animations":{"move":"animation.move"},"scripts":{"initialize":["v.grip = 0;"],"pre_animation":["v.height = v.grip + 1;"],"animate":["move"]}}}},
                 "clips":{"animation.move":{"loop":true,"bones":{"arm":{"position":[0,"v.height",0]}}}},
                 "controllers":{}}
                """);
        var item = new Viewer(PART, 0);
        item.actor("""
                {"actor":{"minecraft:attachable":{"description":{"identifier":"demo:tool",
                 "scripts":{"parent_setup":["v.grip = 2 * q.ground_speed;"]}}}}}
                """);
        assertEquals(1, height(host, 0, Map.of()));
        host.equip(item.setup(), "slot.weapon.mainhand");
        assertEquals(3, height(host, 0, Map.of()));
        assertEquals(3, height(host, 1, Map.of()));
        host.equip("[]", "");
        assertEquals(1, height(host, 1, Map.of()));
    }

    @Test
    void differentFilesOverrideByIdentifierAndKeepTheWinningControllerVersion() {
        var catalog = JsonParser.parseString(Viewer.resolve("""
                {"actors":[],"references":["animation.a","controller.animation.a","controller.render.a"],
                 "files":[{"format_version":"1.8.0","animation_controllers":{"controller.animation.a":{"initial_state":"old"}},
                   "animations":{"animation.a":{"animation_length":1}},
                   "render_controllers":{"controller.render.a":{"geometry":"Geometry.old"}}},
                 {"format_version":"1.20.0","animation_controllers":{"controller.animation.a":{"initial_state":"new"}},
                   "animations":{"animation.a":{"animation_length":2}},
                   "render_controllers":{"controller.render.a":{"geometry":"Geometry.new"}}}]}
                """)).getAsJsonObject();
        assertEquals("1.20.0", catalog.getAsJsonObject("versions").get("controller.animation.a").getAsString());
        assertEquals("new", catalog.getAsJsonObject("controllers").getAsJsonObject("controller.animation.a")
                .get("initial_state").getAsString());
        assertEquals(2, catalog.getAsJsonObject("clips").getAsJsonObject("animation.a").get("animation_length").getAsInt());
        assertEquals("Geometry.new", catalog.getAsJsonObject("render_controllers").getAsJsonObject("controller.render.a")
                .get("geometry").getAsString());
    }

    @Test
    void legacyLocatorKeepsItsOffsetButIgnoresModernRotation() {
        String bone = """
                {"name":"body","pivot":[2,1,0],"locators":{"grip":{"offset":[3,4,0],"rotation":[0,0,90]}}}
                """;
        var legacy = new Viewer("{\"geometry.test\":{\"bones\":[" + bone + "]}}", 0);
        var modern = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},"bones":[%s]}]}
                """.formatted(bone), 0);
        for (var viewer : new Viewer[]{legacy, modern}) {
            var matrix = viewer.draw(0, 0, Map.of()).locators().get("geometry.test").get("grip");
            assertEquals(3, matrix[12]);
            assertEquals(4, matrix[13]);
            assertEquals(viewer == legacy ? 1 : 0, matrix[0], .001f);
        }
    }

    @Test
    void textureMeshUsesUnsignedAlphaAtTheExtrusionThreshold() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test","texture_width":4,"texture_height":1},
                 "bones":[{"name":"root","texture_meshes":["icon"]}]}]}
                """, 0);
        viewer.texture("icon", 4, 1, new String(new char[]{0, 1, 2, 255}));
        var boxes = JsonParser.parseString(viewer.scene()).getAsJsonObject()
                .getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("boxes");
        assertEquals(2, boxes.size());
        assertEquals(2, boxes.get(0).getAsJsonObject().getAsJsonObject("position").get("x").getAsFloat());
    }

    @Test
    void blockExportKeepsFaceBindingsAndOriginalDimensionsWithoutItemTransforms() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                 "item_display_transforms":{"gui":{"rotation":[0,0,90],"rotation_pivot":[1,0,0]}},
                 "bones":[{"name":"body","cubes":[{"origin":[0,-32,0],"size":[2,96,2],
                 "uv":{"north":{"uv":[0,0],"material_instance":"trim"}}}]}]}]}
                """, 0);
        var display = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonObject("display");
        var shift = display.getAsJsonObject("gui").getAsJsonArray("translation");
        assertEquals(1, shift.get(0).getAsFloat(), .001f);
        assertEquals(-1, shift.get(1).getAsFloat(), .001f);
        var block = JsonParser.parseString(viewer.exportBlock("geometry.test")).getAsJsonObject();
        assertTrue(!block.has("display"));
        assertEquals("block/trim", block.getAsJsonObject("textures").get("material_trim").getAsString());
        var element = block.getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(96, element.getAsJsonArray("to").get(1).getAsFloat() - element.getAsJsonArray("from").get(1).getAsFloat());
        assertEquals("#material_trim", element.getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
    }

    @Test
    void missingAndDecodedTextureMeshesShareTheExportersBindings() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.mesh","texture_width":4,"texture_height":2},
                  "bones":[{"name":"root","texture_meshes":["icon","foil"]}]}]}
                """, 0);
        viewer.texture("foil", 1, 1, "ÿ");
        var boxes = JsonParser.parseString(viewer.scene()).getAsJsonObject()
                .getAsJsonArray("bones").get(0).getAsJsonObject().getAsJsonArray("boxes");
        assertEquals(2, boxes.get(0).getAsJsonObject().getAsJsonObject("faces").size());
        assertEquals(6, boxes.get(1).getAsJsonObject().getAsJsonObject("faces").size());
        var item = JsonParser.parseString(viewer.exportGeometry("geometry.mesh")).getAsJsonObject();
        assertEquals("item/icon", item.getAsJsonObject("textures").get("material_icon").getAsString());
        assertEquals("#material_foil", item.getAsJsonArray("elements").get(1).getAsJsonObject()
                .getAsJsonObject("faces").getAsJsonObject("north").get("texture").getAsString());
        var sources = JsonParser.parseString(viewer.blockSources("geometry.mesh")).getAsJsonArray();
        assertEquals("icon", sources.get(0).getAsJsonObject().getAsJsonObject("materials").get("UP").getAsString());
        assertEquals("foil", sources.get(1).getAsJsonObject().getAsJsonObject("materials").get("WEST").getAsString());
    }

    @Test
    void customFitAndLegacyRotationAreIndependentOfTheDefaultExport() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.big","texture_width":16,"texture_height":16},
                  "bones":[{"name":"root","cubes":[{"origin":[0,0,0],"size":[2,64,3],"pivot":[0,0,0],
                  "rotation":[20,30,0],"uv":[0,0]}]}]}]}
                """, 0);
        var original = viewer.exportGeometry("geometry.big");
        var sizes = new String[]{"default", "unbounded", "{\"horizontal\":24,\"below\":16,\"above\":10}"};
        for (int i = 0; i < sizes.length; i++) {
            var item = JsonParser.parseString(viewer.exportItem("geometry.big", "POST_1_21_11", sizes[i])).getAsJsonObject();
            var element = item.getAsJsonArray("elements").get(0).getAsJsonObject();
            assertEquals(new float[]{32, 64, 10}[i], element.getAsJsonArray("to").get(1).getAsFloat(), .001);
            assertEquals(-30, element.getAsJsonObject("rotation").get("y").getAsFloat());
        }
        var legacy = JsonParser.parseString(viewer.exportItem("geometry.big", "PRE_1_21_6", "default")).getAsJsonObject();
        assertTrue(legacy.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("rotation").has("axis"));
        assertEquals(original, viewer.exportGeometry("geometry.big"));
    }

    @Test
    void composedBonesThatDifferOnlyInCaseKeepTheirOwnTracks() {
        var viewer = new Viewer(PART.replace("\"arm\"", "\"Part.arm\""), 0);
        viewer.compose(PART, 0, "");
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                 "animations":{"base":"animation.base","pose":"animation.pose"},"scripts":{"animate":["base","pose"]}}}},
                 "clips":{"animation.base":{"bones":{"Part.arm":{"position":[0,1,0]},"part.arm":{"position":[0,2,0]}}},
                          "animation.pose":{"override_previous_animation":true,"bones":{"Part.arm":{"position":[0,3,0]},
                            "part.arm":{"position":[0,5,0]},"PART.ARM":{"position":[0,8,0]}}}}}
                """);
        var poses = viewer.draw(0, 0, Map.of()).poses().get("geometry.part");
        assertEquals(3, poses[0][13]);
        assertEquals(5, poses[1][13]);
    }

    @Test
    void repeatedPartsKeepDistinctNamesAndPerElementTransforms() {
        var viewer = actorViewer();
        viewer.compose(PART, 0, "arm");
        viewer.compose(PART, 0, "part.arm");
        var bones = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonArray("bones");
        assertEquals("part.arm", bones.get(2).getAsJsonObject().get("parent").getAsString());
        assertEquals("part2.arm", bones.get(2).getAsJsonObject().get("name").getAsString());
        var parts = JsonParser.parseString(viewer.exportParts("geometry.test")).getAsJsonArray();
        assertEquals(3, parts.size());
        for (var entry : parts) {
            assertEquals(1, entry.getAsJsonObject().getAsJsonObject("model").getAsJsonArray("elements").size());
            assertTrue(entry.getAsJsonObject().getAsJsonObject("transform").has("translation"));
        }
    }

    @Test
    void javaPreviewReflectsPivotsAndRetainsOriginalFacePropertiesOnExport() {
        var viewer = new Viewer("""
                {"name":"demo","studio:java":{"textures":{"top":"#all","all":"example:block/wood"},
                 "elements":[{"from":[2,3,4],"to":[6,7,8],"rotation":{"origin":[12,5,8],"axis":"y","angle":45},
                 "faces":{"up":{"texture":"#top","tintindex":2}}}]}}
                """, 0);
        var bone = JsonParser.parseString(viewer.scene()).getAsJsonObject().getAsJsonArray("bones").get(0).getAsJsonObject();
        var box = bone.getAsJsonArray("boxes").get(0).getAsJsonObject();
        assertEquals(-4, box.getAsJsonObject("pivot").get("x").getAsFloat());
        assertEquals(-45, box.getAsJsonObject("rotation").get("y").getAsFloat());
        assertEquals("example:block/wood", box.getAsJsonObject("instances").get("UP").getAsString());
        var exported = JsonParser.parseString(viewer.exportGeometry("demo")).getAsJsonObject()
                .getAsJsonArray("elements").get(0).getAsJsonObject();
        assertEquals(12, exported.getAsJsonObject("rotation").getAsJsonArray("origin").get(0).getAsFloat());
        var face = exported.getAsJsonObject("faces").getAsJsonObject("up");
        assertEquals("#top", face.get("texture").getAsString());
        assertEquals(2, face.get("tintindex").getAsInt());
    }

    @Test
    void tracksMoveTheNamedBoneAndChildrenAcrossCaseDifferences() {
        var viewer = new Viewer("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.test","texture_width":16,"texture_height":16},
                  "bones":[{"name":"Hand","parent":"Arm","pivot":[2,0,0]},{"name":"aRM"}]}]}
                """, 0);
        viewer.animate("""
                {"bones":{"ARM":{"position":[3,4,5]},"hand":{"position":[6,0,0]}}}
                """);
        var pose = viewer.draw(0, 0, Map.of()).poses().get("geometry.test");
        assertEquals(9, pose[0][12]);
        assertEquals(4, pose[0][13]);
        assertEquals(3, pose[1][12]);
    }

    @Test
    void differentlySpelledTracksAccumulateOnEveryModelVariant() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.base"},"bones":[{"name":"Arm"}]}]}
                """, 0);
        viewer.variant("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.other"},"bones":[{"name":"arm"}]}]}
                """, 0);
        viewer.animate("""
                {"override_previous_animation":true,"bones":{"arm":{"position":[2,0,0],"scale":[2,1,1]},
                          "ARM":{"position":[4,0,0],"scale":[3,1,1]}}}
                """);
        var poses = viewer.draw(0, 0, Map.of()).poses();
        for (String id : List.of("geometry.base", "geometry.other")) {
            assertEquals(6, poses.get(id)[0][12]);
            assertEquals(6, poses.get(id)[0][0]);
        }
    }

    @Test
    void trackOrderUsesAuthoredKeysBeforeMatchingBoneNames() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},
                    "bones":[{"name":"Arm","pivot":[1,2,3]}]}]}
                """, 0);
        viewer.animate("""
                {"bones":{"arm":{"position":[2,0,0]},"Arm":{"position":["1+2*this",0,0]}}}
                """);
        assertEquals(5, viewer.draw(0, 0, Map.of()).poses().get("geometry.test")[0][12]);
        viewer.animate("""
                {"bones":{"arm":{"position":["1+2*this",0,0]},"Arm":{"position":[2,0,0]}}}
                """);
        assertEquals(9, viewer.draw(0, 0, Map.of()).poses().get("geometry.test")[0][12]);
    }

    @Test
    void positionScriptsReadThePivotRelativeToTheParentOrModelOrigin() {
        var viewer = new Viewer("""
                {"minecraft:geometry":[{"description":{"identifier":"geometry.test"},"bones":[
                  {"name":"base","pivot":[5,7,9]},{"name":"child","parent":"base","pivot":[2,3,4]}]}]}
                """, 0);
        viewer.animate("""
                {"bones":{"base":{"position":["this","this","this"]},
                          "child":{"position":["this","this","this"]}}}
                """);
        var pose = viewer.draw(0, 0, Map.of()).poses().get("geometry.test");
        assertArrayEquals(new float[]{5, -17, 9}, new float[]{pose[0][12], pose[0][13], pose[0][14]});
        assertArrayEquals(new float[]{2, -21, 4}, new float[]{pose[1][12], pose[1][13], pose[1][14]});
    }

    @Test
    void mixedCaseActorReferencesPlayTheSelectedClipAndDrawTheLastDeclaredSurface() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "geometry":{"default":"geometry.test"},"textures":{"first":"skin","second":"armor"},
                  "render_controllers":["controller.render.test"],"scripts":{"animate":["run"]},
                  "animations":{"RUN":"controller.animation.test","step":"animation.test"}}}},
                 "controllers":{"controller.animation.Test":{"states":{"default":{"animations":["STEP"]}}}},
                 "clips":{"animation.Test":{"bones":{"arm":{"position":[0,3,0]}}},"animation.Other":{"bones":false}},
                 "render_controllers":{
                   "controller.render.test":{"geometry":"Geometry.default","textures":["Texture.first"]},
                   "controller.render.TEST":{"geometry":"Geometry.default","textures":["Texture.second"]}}}
                """);
        var frame = viewer.draw(0, 0, Map.of());
        assertEquals(3, frame.poses().get("geometry.test")[0][13]);
        assertEquals(List.of("armor"), frame.layers().getFirst().textures());
    }

    @Test
    void mixedCaseVariantsUseTheModelIdentifierForDrawsBindingsAndBoneQueries() {
        var viewer = actorViewer();
        viewer.actor("""
                {"actor":{"minecraft:client_entity":{"description":{"identifier":"demo:test",
                  "geometry":{"default":"GEOMETRY.TEST","other":"GEOMETRY.ALT"},
                  "queryable_geometry":"geometry.OTHER","textures":{"skin":"skin"},
                  "render_controllers":["controller.render.test"]}}},
                 "render_controllers":{"controller.render.test":{
                   "geometry":"Geometry.other","textures":["Texture.skin"],
                   "light_color_multiplier":"q.get_locator_offset('choice',0)"}}}
                """);
        viewer.variant("""
                {"format_version":"1.12.0","minecraft:geometry":[{
                  "description":{"identifier":"geometry.Alt"},
                  "bones":[{"name":"arm","locators":{"choice":[1,0,0]}}]}]}
                """, 0);
        var frame = viewer.draw(0, 0, Map.of());
        var layer = frame.layers().getFirst();
        assertEquals("geometry.Alt", layer.geometry());
        assertTrue(frame.poses().containsKey(layer.geometry()));
        assertEquals(1, layer.light());
        assertTrue(JsonParser.parseString(viewer.bindings()).getAsJsonObject().has(layer.geometry()));
    }
}
