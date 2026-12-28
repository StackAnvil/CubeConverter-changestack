/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.ActorScripts;
import net.pistonmaster.cubeconverter.converter.ItemExportOptions;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.particle.ParticleDefinition;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ActorRenderContext;
import net.pistonmaster.cubeconverter.model.impl.java.JavaItemModel;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;


import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class PackResourcesTest {
    private final List<PackResources.Problem> problems = new ArrayList<>();

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @SafeVarargs
    private final PackResources resources(PackFiles<byte[]>... packs) {
        var layers = new ArrayList<PackResources.Layer>();
        for (var pack : packs) layers.add(new PackResources.Layer("layer" + layers.size(), pack));
        return new PackResources(layers, "1.21.0", problems::add);
    }

    @Test
    void shortAtlasArraysKeepUnchangedLowerSlots() {
        var base = bytes("""
                {"texture_data":{"crop":{"textures":["seed","grown"]},"tool":{"textures":["a","b"]}}}
                """);
        var top = bytes("""
                {"texture_data":{"crop":{"textures":["new"]},"tool":{"textures":"single"}}}
                """);
        var packs = resources(PackFiles.of(Map.of("textures/terrain_texture.json", base, "textures/item_texture.json", base)),
                PackFiles.of(Map.of("textures/terrain_texture.json", top, "textures/item_texture.json", top)));
        assertEquals("new", packs.terrainTextures().get("crop").path(0));
        assertEquals("grown", packs.terrainTextures().get("crop").path(1));
        assertEquals("grown", packs.itemTextures().get("crop").path(1));
        assertEquals("single", packs.itemTextures().get("tool").path(1));
    }

    @Test
    void firstItemPathWinsWithinEachPackRegardlessOfArchiveOrder() {
        String item = """
                {"minecraft:item":{"description":{"identifier":"minecraft:RaBBiT_HiDe"},"components":{"minecraft:icon":"%s"}}}
                """;
        var files = new LinkedHashMap<String, byte[]>();
        files.put("items/z.json", bytes(item.formatted("last")));
        files.put("items/a.json", bytes(item.formatted("First")));
        var lower = PackFiles.of(Map.of("items/0.json", bytes(item.formatted("base"))));
        for (int i = 0; i < 2; i++) {
            var packs = resources(lower, PackFiles.of(files));
            assertEquals("First", packs.items().get("minecraft:rabbit_hide").icon());
            assertTrue(packs.itemsWithOverrides(List.of("RABBIT_HIDE"), List.of()).isEmpty());
            files.put("items/z.json", files.remove("items/z.json"));
        }
    }

    @Test
    void onlyCompatibleLayersContributeResources() {
        var base = PackFiles.of(Map.of("manifest.json", bytes("""
                {"header":{"min_engine_version":[1,21,0]}}
                """), "texts/en_US.lang", bytes("key=base")));
        var future = PackFiles.of(Map.of("manifest.json", bytes("""
                {"header":{"min_engine_version":[1,21,1]}}
                """), "texts/en_US.lang", bytes("key=future")));
        assertEquals("base", resources(base, future).language("en_US").get("key"));
        assertEquals(List.of("layer1"), problems.stream().map(PackResources.Problem::pack).toList());
    }

    @Test
    void packSettingsUseExactNamesAndTheHighestCompatibleDefaultOfTheRequestedType() {
        var base = PackFiles.of(Map.of("manifest.json", bytes("""
                {"format_version":3,"header":{},"settings":[
                  {"type":"label","text":"Controls"},
                  {"type":"slider","text":"Size","name":"test:size","min":1,"max":5,"step":1,"default":3},
                  {"type":"toggle","text":"Glow","name":"test:glow","default":true},
                  {"type":"dropdown","text":"Model","name":"test:model","default":"high","options":[
                    {"name":"high","text":"High"},{"name":"low","text":"Low"}]},
                  {"type":"multiselect","text":"Colors","name":"test:colors","defaults":["red","blue"],"options":[
                    {"name":"red","text":"Red"},{"name":"green","text":"Green"},{"name":"blue","text":"Blue"}]}
                ]}
                """)));
        var top = PackFiles.of(Map.of("manifest.json", bytes("""
                {"format_version":3,"header":{},"settings":[
                  {"type":"slider","text":"Size","name":"test:size","min":1,"max":5,"step":1,"default":2}]}
                """)));
        var broken = PackFiles.of(Map.of("manifest.json", bytes("""
                {"format_version":3,"header":{},"settings":[{"type":"slider","name":"test:size"}]}
                """)));
        var legacy = PackFiles.of(Map.of("manifest.json", bytes("""
                {"format_version":2,"header":{},"settings":[
                  {"type":"toggle","text":"Glow","name":"test:glow","default":false}]}
                """)));
        var settings = resources(base, top, broken, legacy).settings();
        assertEquals(2, settings.slider("test:size"));
        assertEquals(0, settings.slider("test:glow"));
        assertEquals(0, settings.slider("size"));
        assertTrue(settings.enabled("test:glow"));
        assertFalse(settings.enabled("TEST:GLOW"));
        assertFalse(settings.enabled("test:size"));
        assertTrue(settings.selected("test:model", "high"));
        assertFalse(settings.selected("test:model", "low"));
        assertTrue(settings.selected("test:colors", "blue"));
        assertTrue(settings.selected("test:colors", "red"));
        assertFalse(settings.selected("test:colors", "RED"));
        assertFalse(settings.selected("test:colors", "green"));
        assertFalse(settings.selected("test:size", "2"));
        assertEquals(List.of("layer2"), problems.stream().map(PackResources.Problem::pack).toList());
    }

    @Test
    void performanceTiersAboveFiveTieAtTheHighestProfile() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"subpacks":[{"folder_name":"first","memory_performance_tier":7},
                             {"folder_name":"second","memory_performance_tier":6},
                             {"folder_name":"low","memory_performance_tier":4}]}
                """));
        assertEquals("second", doc.preferredSubpack(5).folder());
        assertEquals("low", doc.preferredSubpack(4).folder());
    }

    @Test
    void malformedAtlasTilesDoNotHideOtherTilesOrValidLowerDefinitions() {
        var lower = PackFiles.of(Map.of("textures/item_texture.json", bytes("""
                {"texture_data":{"tool":{"textures":"textures/base"}}}
                """)));
        var atlas = bytes("""
                {"padding":null,"texture_data":{
                  "tool":{"textures":"textures/bad","quad":false},
                  "icon":{"textures":"textures/icon"},
                  "broken":{"textures":[{"path":"textures/other","weight":1.5}]}
                }}
                """);
        var packs = resources(lower, PackFiles.of(Map.of("textures/item_texture.json", atlas,
                "textures/terrain_texture.json", atlas)));
        assertEquals("textures/base", packs.itemTextures().get("tool").path(0));
        assertEquals("textures/icon", packs.itemTextures().get("icon").path(0));
        assertEquals("textures/icon", packs.terrainTextures().get("icon").path(0));
        assertFalse(packs.itemTextures().containsKey("broken"));
        assertTrue(problems.stream().anyMatch(problem -> problem.cause().getMessage().contains("tool.quad")));
    }

    @Test
    void malformedObjectLocatorsDoNotReplaceWorkingGeometry() {
        var lower = PackFiles.of(Map.of("models/entity/base.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                  "bones":[{"name":"body","locators":{"hat":[0,8,0]}}]}]}
                """)));
        var upper = PackFiles.of(Map.of("models/entity/override.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                  "bones":[{"name":"body","locators":{"hat":{"offset":[0,2,0]}}}]}]}
                """)));
        var model = resources(lower, upper).entityModel("geometry.actor");
        assertEquals(8, model.bones().get(0).getGeometry().locators().get("hat").offset().getY());
        assertTrue(problems.stream().anyMatch(problem -> problem.cause().getMessage().contains("hat.rotation")));
        var original = new GeometryCatalog(null, List.of(lower));
        assertTrue(new GeometryCatalog(original, List.of(upper)).shares("geometry.actor", original));
    }

    @Test
    void aMalformedRawFileLeavesUnrelatedGeometryAndLowerDefinitionsAvailable() {
        var base = new GeometryCatalog(null, List.of(PackFiles.of(Map.of(
                "models/base.json", bytes("{\"geometry.base\":{}}")))));
        for (String invalid : List.of("{", "null", "[]", "{\"minecraft:geometry\":[{}]}")) {
            var top = new GeometryCatalog(base, List.of(PackFiles.of(Map.of(
                    "models/base.json", bytes(invalid), "models/other.json", bytes("{\"geometry.other\":{}}")))));
            assertTrue(top.shares("geometry.base", base));
            assertNotNull(top.model("geometry.other"));
        }
    }

    @Test
    void geometryChecksUseTheDeclaringFilesSchemaBeforeAnyModelIsPublished() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"}},
                  {"description":{"identifier":"geometry.other"},"bones":[{"name":"arm",%s}]}]}
                """;
        var flags = "\"reset\":true";
        var mesh = "\"texture_meshes\":[{\"texture\":\"icon\",\"scale\":2}]";
        var turn = "\"cubes\":[{\"uv\":{\"south\":{\"uv\":[0,0],\"uv_rotation\":90}}}]";
        for (String change : List.of(flags, mesh, turn, "\"debug\":1")) {
            var old = resources(PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.19.29", change)))));
            assertNotNull(old.model("geometry.actor"));
            var strict = resources(PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.19.30", change)))));
            assertNull(strict.model("geometry.actor"));
            assertNull(strict.model("geometry.other"));
        }
        var rotated = resources(PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.21.0", turn)))));
        assertNotNull(rotated.model("geometry.other"));
    }

    @Test
    void faceRotationIsIgnoredThenRejectedUntilFormat121() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"arm","cubes":[{"size":[2,2,2],
                  "uv":{"north":{"uv":[0,0],"uv_rotation":90}}}]}]}]}
                """;
        for (String version : List.of("1.12.0", "1.19.29", "1.19.30", "1.21.0")) {
            var pack = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version)))));
            if (version.equals("1.19.30")) {
                assertNull(pack.model("geometry.actor"));
                continue;
            }
            var item = pack.model("geometry.actor").toJavaItemModel("item", ItemExportOptions.MODERN);
            var north = item.toJson().getAsJsonArray("elements").get(0).getAsJsonObject()
                    .getAsJsonObject("faces").getAsJsonObject("north");
            assertEquals(version.equals("1.21.0") ? 90 : 0, north.has("rotation") ? north.get("rotation").getAsInt() : 0);
        }
    }

    @Test
    void invalidTextureMeshShorthandDoesNotMaskTheLowerModel() {
        var lower = PackFiles.of(Map.of("models/item.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.item"},
                 "bones":[{"name":"lower"}]}]}
                """)));
        var replacement = """
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.item"},
                 "bones":[{"name":"upper","texture_meshes":%s}]}]}
                """;
        for (String mesh : List.of("[]", "[\"icon\"]", "[{}]", "[{\"texture\":\"icon\",\"position\":[0,0]}]")) {
            var upper = PackFiles.of(Map.of("models/other.json", bytes(replacement.formatted(mesh))));
            assertEquals("lower", resources(lower, upper).model("geometry.item").bones().get(0).getName());
        }
    }

    @Test
    void outOfRangeFloatsRejectTheWholeModelFileBeforeLayering() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"}},
                 {"description":{"identifier":"geometry.other"},"bones":[{"name":"arm",%s}]}]}
                """;
        for (String version : List.of("1.12.0", "1.21.0")) {
            for (String values : List.of("\"pivot\":[1e100,0,0]", "\"inflate\":-1e100")) {
                var pack = PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version, values))));
                assertNull(resources(pack).model("geometry.actor"), version + " " + values);
            }
        }
    }

    @Test
    void aDisabledDebugBoneRejectsSiblingModelsInTheSameFile() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"}},
                  {"description":{"identifier":"geometry.other"},"bones":[{"name":"arm","debug":%s}]}]}
                """;
        for (String version : List.of("1.12.0", "1.21.0")) {
            var disabled = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version, false)))));
            assertNull(disabled.model("geometry.actor"));
            var enabled = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version, true)))));
            assertNotNull(enabled.model("geometry.actor"));
        }
    }

    @Test
    void modernFilesIgnoreLegacyBoneVisibilityUntilUnknownFieldsBecomeErrors() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"arm","neverRender":true,"reset":true,
                  "cubes":[{"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}]}]}]}
                """;
        for (String version : List.of("1.12.0", "1.19.29")) {
            var pack = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version)))));
            var model = pack.model("geometry.actor");
            assertFalse(model.bones().get(0).getGeometry().neverRender());
            assertFalse(model.bones().get(0).getGeometry().reset());
            assertEquals(1, model.toJavaItemModel("item", ItemExportOptions.MODERN).toJson().getAsJsonArray("elements").size());
        }
        var strict = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted("1.19.30")))));
        assertNull(strict.model("geometry.actor"));
    }

    @Test
    void modernBonesSkipLegacyBindPosesAndReadBindingsFromFormat116() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"arm","bind_pose_rotation":[45,0,0],"binding":"'head'",
                  "cubes":[{"size":[2,2,2],"uv":[0,0]}]}]}]}
                """;
        for (String version : List.of("1.12.0", "1.14.0", "1.16.0")) {
            var pack = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted(version)))));
            var bone = pack.model("geometry.actor").bones().get(0);
            assertEquals(0, bone.getCubes().get(0).getRotation().getX());
            assertEquals(version.equals("1.16.0") ? "'head'" : null, bone.getGeometry().binding());
        }
    }

    @Test
    void unrecognizedParentValuesLeaveOlderModelsAtTheRoot() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"body","parent":{}},{"name":"arm","parent":2},{"name":"head","parent":true}]}]}
                """;
        var pack = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted("1.12.0")))));
        var bones = pack.model("geometry.actor").bones();
        assertEquals("", bones.get(0).getParent());
        assertEquals("", bones.get(1).getParent());
        assertEquals("true", bones.get(2).getParent());
        var strict = resources(PackFiles.of(Map.of("models/item.json", bytes(file.formatted("1.19.30")))));
        assertNull(strict.model("geometry.actor"));
    }

    @Test
    void aSelfParentDoesNotBreakExportOfAVersionedPackModel() {
        var file = """
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"Body","parent":"body","cubes":[{"size":[2,2,2],"uv":[0,0]}]}]}]}
                """;
        var pack = resources(PackFiles.of(Map.of("models/item.json", bytes(file))));
        assertDoesNotThrow(() -> pack.model("geometry.actor").toJavaMultiItemModel("item"));
    }

    @Test
    void modernGeometryAcceptsNumericFlagsAndSkipsNullShapes() {
        var pack = PackFiles.of(Map.of("models/actor.json", bytes("""
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"arm","pivot":[true,false,true],"locators":null,"cubes":[null,
                   {"size":[1,2,3],"uv":[true,false],"inflate":true}]}]}]}
                """)));
        var bone = resources(pack).model("geometry.actor").bones().get(0);
        assertArrayEquals(new float[]{1, 0, 1}, bone.getPivot().toArray());
        assertEquals(1, bone.getCubes().size());
        var cube = bone.getCubes().get(0);
        assertEquals(1, cube.getInflate());
        assertEquals(1, cube.getUvMap().boxOrigin().getX());
    }

    @Test
    void fractionalTextureSizesUseWholePixelsWithoutDroppingTheFile() {
        var file = """
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor",
                 "texture_width":64.8,"texture_height":32.25}},{"description":{"identifier":"geometry.other"}}]}
                """;
        var pack = resources(PackFiles.of(Map.of("models/actor.json", bytes(file))));
        assertNotNull(pack.model("geometry.other"));
        var model = pack.model("geometry.actor");
        assertEquals(64, model.textureSize().getX());
        assertEquals(32, model.textureSize().getY());
    }

    @Test
    void geometryVersionsUseTheTargetEngineAndKeepTheirSchemaOnExport() {
        var file = """
                {%s"minecraft:geometry":[{"description":{"identifier":"geometry.actor"}}]}
                """;
        for (String invalid : List.of("", "\"format_version\":\"1.11.0\",", "\"format_version\":\"1.21.1\",",
                "\"format_version\":\"1.12.0-beta.1\",", "\"format_version\":[1,21,0],")) {
            var pack = PackFiles.of(Map.of("models/actor.json", bytes(file.formatted(invalid))));
            assertNull(resources(pack).model("geometry.actor"));
        }
        for (String version : List.of("1.12", "1.12.0+build.1", "1.12.0+" + "a.".repeat(4096) + "b")) {
            var input = file.formatted("\"format_version\":\"" + version + "\",");
            var model = resources(PackFiles.of(Map.of("models/actor.json", bytes(input)))).model("geometry.actor");
            assertEquals("1.12.0", model.toJson().get("format_version").getAsString());
        }
    }

    @Test
    void prereleaseGeometryDoesNotEnableTheNextStableFormat() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "item_display_transforms":{"gui":{"fit_to_frame":true}}}]}
                """;
        for (String invalid : List.of("1.21.0-beta.1", "1.21.0-01", "1.21+build")) {
            var pack = PackFiles.of(Map.of("models/actor.json", bytes(file.formatted(invalid))));
            assertNull(resources(pack).model("geometry.actor"));
        }
        var stable = PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.21.0+build.2"))));
        assertNotNull(resources(stable).model("geometry.actor"));
    }

    @Test
    void malformedPolygonBuffersCannotSuppressAnotherModel() {
        var lower = PackFiles.of(Map.of("models/base.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.item"},
                 "bones":[{"name":"lower"}]}]}
                """)));
        var file = """
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.item"}},
                 {"description":{"identifier":"geometry.mesh"},"bones":[{"name":"body","poly_mesh":%s}]}]}
                """;
        for (String mesh : List.of("{\"polys\":[[0,1,2]]}", "{\"polys\":[[[0,0,0],[1,1,1]]]}",
                "{\"polys\":\"tri_list\",\"positions\":[[0,1]]}", "{\"polys\":\"quad_list\",\"uvs\":[[0,0,1]]}")) {
            var upper = PackFiles.of(Map.of("models/poly.json", bytes(file.formatted(mesh))));
            assertEquals("lower", resources(lower, upper).model("geometry.item").bones().get(0).getName());
        }
    }

    @Test
    void shelfDisplayRequiresFormat12640AndEmptyContextsAreSkipped() {
        var file = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "item_display_transforms":{"gui":null,"shelf":{"translation":[0,3,0]}}}]}
                """;
        var old = PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.26.39"))));
        var current = PackFiles.of(Map.of("models/actor.json", bytes(file.formatted("1.26.40"))));
        var oldPack = new PackResources(List.of(new PackResources.Layer("old", old)), "1.26.70", problems::add);
        assertNull(oldPack.model("geometry.actor"));
        var newPack = new PackResources(List.of(new PackResources.Layer("test", current)), "1.26.70", problems::add);
        var model = newPack.model("geometry.actor");
        assertEquals(3, model.itemDisplayTransforms().get("shelf").translation().getY());
        assertFalse(model.itemDisplayTransforms().containsKey("gui"));
    }

    @Test
    void invalidGeometryNamesAlsoRejectEarlierSiblings() {
        var document = """
                {"format_version":"1.21.0","minecraft:geometry":[
                    {"description":{"identifier":"geometry.valid"}},
                    {"description":{"identifier":"%s"}}]}
                """;
        for (String name : List.of("bad", "geometry.", "geometry.bad name")) {
            var pack = PackFiles.of(Map.of("models/file.json", bytes(document.formatted(name))));
            assertNull(resources(pack).model("geometry.valid"));
        }
    }

    @Test
    void namespacedGeometryRequiresTheMinecraftPrefixAndFormat11930() {
        var document = """
                {"format_version":"%s","minecraft:geometry":[{"description":{"identifier":"%s"}}]}
                """;
        String name = "minecraft:geometry.wing/left+1";
        for (String file : List.of(document.formatted("1.12.0", name),
                document.formatted("1.19.30", "demo:geometry.wing"))) {
            assertTrue(resources(PackFiles.of(Map.of("models/wing.json", bytes(file)))).models().isEmpty());
        }
        var file = document.formatted("1.19.30", name);
        assertNotNull(resources(PackFiles.of(Map.of("models/wing.json", bytes(file)))).model(name));
    }

    @Test
    void legacyGeometryConvertsFlagsWithoutOverridingAnInheritedMirror() {
        var file = """
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                 "bones":[{"name":"arm","mirror":true,"render_group_id":2.5,"cubes":[{"mirror":0}],
                   "texture_meshes":[{"texture":"item","use_pixel_depth":0}],
                   "locators":{"tip":{"offset":[0,0,0],"rotation":[0,0,0],"ignore_inherited_scale":1}}}]}]}
                """;
        var bone = resources(PackFiles.of(Map.of("models/actor.json", bytes(file))))
                .model("geometry.actor").bones().get(0);
        assertTrue(bone.getCubes().get(0).isMirror());
        assertEquals(2, bone.getGeometry().renderGroupId());
        assertFalse(bone.getGeometry().textureMeshes().get(0).usePixelDepth());
        assertTrue(bone.getGeometry().locators().get("tip").ignoreInheritedScale());
    }

    @Test
    void rawGeometryUsesTheUpperLayerAndIsolatesConflictingDefinitions() {
        var lower = new GeometryCatalog(null, List.of(PackFiles.of(Map.of(
                "models/base.json", bytes("{\"geometry.a\":{\"bones\":[]}}")))));
        var upper = new GeometryCatalog(lower, List.of(PackFiles.of(Map.of(
                "models/new.json", bytes("""
                        {"minecraft:geometry":[{"description":{"identifier":"geometry.a"}}],
                         "geometry.b":{"texturewidth":16}}
                        """),
                "models/conflict.json", bytes("{\"geometry.b\":{\"texturewidth\":32}}")))));
        assertFalse(upper.shares("geometry.a", lower));
        assertTrue(upper.model("geometry.a").has("minecraft:geometry"));
        assertTrue(lower.model("geometry.a").has("geometry.a"));
        assertThrows(IllegalArgumentException.class, () -> upper.model("geometry.b"));
        assertNull(lower.model("geometry.b"));
    }

    @Test
    void rawEntitiesUseTheTopPackVersionAndResolveOnlyTheRequestedIdentifier() {
        var files = PackFiles.of(Map.of(
                "entity/a.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"probe","min_engine_version":"1.0.0"}}}
                        """),
                "entity/b.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"probe","min_engine_version":"1.20.0"}}}
                        """)));
        var top = PackFiles.of(Map.of("manifest.json", bytes("{header:{min_engine_version:[1,15,0]}}")));
        var actors = new EntityCatalog(List.of(files, top), "1.21.0");
        assertEquals("1.0.0", actors.resolve("probe").getAsJsonObject("description").get("min_engine_version").getAsString());
        assertNull(actors.resolve("missing"));
        assertEquals("1.0.0", resources(files, top).entityDescription("minecraft:probe")
                .get("min_engine_version").getAsString());
    }

    @Test
    void newestCompatibleEntityWinsEvenWhenAnOlderFileIsInTheTopPack() {
        var base = PackFiles.of(Map.of(
                "manifest.json", bytes("{header:{min_engine_version:[1,20,0]}}"),
                "entity/pig.json", bytes("""
                        {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                         "min_engine_version":"1.18.0","textures":{"skin":"current"}}}}
                        """)));
        var top = PackFiles.of(Map.of(
                "pack_manifest.json", bytes("{header:{min_engine_version:[1,18,0]}}"),
                "entity/old.json", bytes("""
                        {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                         "min_engine_version":"1.10.0","textures":{"skin":"old"}}}}
                        """)));
        var selected = new EntityCatalog(List.of(base, top), "1.21.0").resolve("demo:pig");
        assertEquals("current", selected.getAsJsonObject("description").getAsJsonObject("textures").get("skin").getAsString());
        assertEquals("current", resources(base, top).entities().get("demo:pig").resources().textures().get("skin"));
    }

    @Test
    void sameVersionFilesApplyInPathOrderWithinAPackAndThenInLayerOrder() {
        String definition = """
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                 "min_engine_version":"1.10.0","textures":{"skin":"%s"}}}}
                """;
        var files = new LinkedHashMap<String, byte[]>();
        files.put("entity/z.json", bytes(definition.formatted("last")));
        files.put("entity/a.json", bytes(definition.formatted("first")));
        var base = PackFiles.of(files);
        var top = PackFiles.of(Map.of("entity/a.json", bytes(definition.formatted("override"))));
        var selected = resources(base).entities().get("demo:pig");
        assertNotNull(selected);
        assertEquals("last", selected.resources().textures().get("skin"));
        var raw = new EntityCatalog(List.of(base), "1.21.0").resolve("demo:pig");
        assertEquals("last", raw.getAsJsonObject("description").getAsJsonObject("textures").get("skin").getAsString());
        assertEquals("override", resources(base, top).entities().get("demo:pig").resources().textures().get("skin"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void differentEntityVersionsDoNotShareTextures() {
        var base = PackFiles.of(Map.of("entity/a.json", bytes("""
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                 "textures":{"skin":"base"}}}}
                """)));
        var top = PackFiles.of(Map.of("entity/a.json", bytes("""
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                 "min_engine_version":"1.20.0","geometry":{"default":"geometry.new"}}}}
                """)));
        var actor = resources(base, top).entities().get("demo:pig").resources();
        assertEquals("geometry.new", actor.geometries().get("default"));
        assertTrue(actor.textures().isEmpty());
    }

    @Test
    void clientEntityVersionsRankPrereleasesNumericallyAndIgnoreBuildMetadata() {
        String definition = """
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                 "min_engine_version":"%s","textures":{"skin":"%s"}}}}
                """;
        var alpha = PackFiles.of(Map.of(
                "entity/a.json", bytes(definition.formatted("1.21.0-beta.10", "newer")),
                "entity/z.json", bytes(definition.formatted("1.21.0-beta.9", "older"))));
        var release = PackFiles.of(Map.of("entity/pig.json", bytes(definition.formatted("1.21", "release"))));
        var build = PackFiles.of(Map.of("entity/pig.json", bytes(definition.formatted("1.21.0+build", "build"))));
        var selected = resources(alpha).entities().get("demo:pig");
        assertNotNull(selected);
        assertEquals("newer", selected.resources().textures().get("skin"));
        assertEquals("release", resources(release, alpha).entities().get("demo:pig").resources().textures().get("skin"));
        assertEquals("release", resources(build, release).entities().get("demo:pig").resources().textures().get("skin"));
        assertEquals("build", resources(release, build).entities().get("demo:pig").resources().textures().get("skin"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void malformedEntityVersionsDoNotDisplaceCompatibleDefinitions() {
        String definition = """
                {"format_version":"1.26.0","minecraft:client_entity":{"description":{"identifier":"demo:pig",
                 "min_engine_version":%s,"textures":{"skin":"%s"}}}}
                """;
        var base = PackFiles.of(Map.of("entity/a.json", bytes(definition.formatted("\"1.8.0\"", "base"))));
        for (String invalid : List.of("[1,20,0]", "1", "\"1.020.0\"", "\"1.20.0-rc.01\"", "\"1.20-beta\"", "\"1+build\"")) {
            problems.clear();
            var top = PackFiles.of(Map.of("entity/z.json", bytes(definition.formatted(invalid, "invalid"))));
            assertEquals("base", resources(base, top).entities().get("demo:pig").resources().textures().get("skin"), invalid);
            assertEquals(List.of("entity/z.json"), problems.stream().map(PackResources.Problem::path).toList());
        }
    }

    @Test
    void rawEntityCatalogSkipsUnreadableManifestVersionsAndIncompatibleOverrides() {
        var base = PackFiles.of(Map.of(
                "entity/pig.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"demo:pig","textures":{"skin":"base"}}}}
                        """)));
        var future = PackFiles.of(Map.of(
                "pack_manifest.json", bytes("{header:{min_engine_version:[99,0,0]}}"),
                "entity/pig.json", bytes("""
                        {"minecraft:client_entity":{"description":{"identifier":"demo:pig","textures":{"skin":"future"}}}}
                        """)));
        for (String invalid : List.of("null", "{", "{header:{min_engine_version:'bad'}}")) {
            var upper = PackFiles.of(Map.of("manifest.json", bytes(invalid)));
            var selected = new EntityCatalog(List.of(base, future, upper), "1.21.0").resolve("demo:pig");
            assertEquals("base", selected.getAsJsonObject("description").getAsJsonObject("textures").get("skin").getAsString());
        }
    }

    @Test
    void preservesLegacyControllersBeforeModernRootsAndAppliesOverrides() {
        var plan = ActorScripts.read(PackJson.object("""
                {"animations":{"walk":"animation.walk"},"animation_controllers":[{"old":"controller.animation.old"}],
                 "scripts":{"initialize":"variable.ready = 1;","animate":[{"walk":"query.speed"}]}}
                """), Map.of("walk", "animation.run"));
        assertEquals("animation.run", plan.aliases().get("walk"));
        assertEquals(List.of("variable.ready = 1;"), plan.scripts().initialize());
        assertEquals(List.of(new ActorScripts.Root("controller.animation.old", "", true),
                new ActorScripts.Root("walk", "query.speed", false)), plan.roots());
    }

    @Test
    void indexesAnimationLayersWithoutFoldingControllerNames() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("animations/a.json", bytes("{animations:{Walk:{loop:true}}}"));
        files.put("animations/b.json", bytes("{animations:{walk:{loop:false}}}"));
        files.put("animation_controllers/a.json", bytes("{animation_controllers:{Mixed:{initial_state:'a'}}}"));
        files.put("animation_controllers/b.json", bytes("{animation_controllers:{Mixed:{initial_state:'b'}}}"));
        var pack = PackFiles.of(files);
        assertFalse(ActorDefinitions.ANIMATIONS.layer(pack, true).get("walk").value().get("loop").getAsBoolean());
        assertThrows(IllegalArgumentException.class, () -> ActorDefinitions.CONTROLLERS.layer(pack, true));
        assertEquals("b", ActorDefinitions.CONTROLLERS.layer(pack, false).get("Mixed").value().get("initial_state").getAsString());
    }

    @Test
    void resolvesNestedLocalizedSkinsAndCustomGeometryWithoutLeavingThePack() throws Exception {
        var assets = new ClassicSkinPack(PackFiles.of(Map.of(
                "a/manifest.json", bytes("{modules:[{type:'skin_pack'}]}"),
                "a/skins.json", bytes("{localization_name:'crew',skins:[{localization_name:'pilot',texture:'pilot.png'}]}"),
                "a/texts/en_US.lang", bytes("skin.crew.pilot=Captain\n"),
                "a/geometry.json", bytes("{'geometry.pilot:geometry.base':{}}"),
                "a/pilot.png", new byte[0], "a/../outside.png", new byte[0])), "en_US");
        var pilot = assets.catalog().skins().get(0);
        assertEquals("Captain", pilot.name());
        assertTrue(assets.definesGeometry("geometry.pilot"));
        assertEquals("a/pilot.png", assets.image(pilot.texture()));
        assertNull(assets.image("../outside.png"));
    }

    @Test
    void decodesParticleAppearanceSeparatelyFromMotion() throws Exception {
        var effect = ParticleDefinition.read(PackJson.object("""
                {"particle_effect":{"description":{"identifier":"test:smoke",
                  "basic_render_parameters":{"material":"particles_blend","texture":"textures/smoke"}},
                  "components":{"minecraft:particle_appearance_lighting":{},
                  "minecraft:particle_appearance_tinting":{"color":[1,0,0,1]}}}}
                """));
        assertEquals("textures/smoke", effect.appearance().texture());
        assertTrue(effect.appearance().lighting());
        assertEquals(1, effect.appearance().tint().stops().size());
    }

    @Test
    void mapsTheLastGlyphAndMeasuresOnlyInsideTheCell() {
        assertEquals(Character.MAX_VALUE, BitmapFont.rows(255).get(15).charAt(15));
        assertEquals(3, BitmapFont.inkWidth((x, y) -> y == 4 && (x == 10 || x == 16) ? 0xff000000 : 0, 8, 3, 8, 2));
        assertEquals(0, BitmapFont.inkWidth((x, y) -> 0x00ffffff, 0, 0, 8, 8));
    }

    @Test
    void numericIconValuesDoNotResolveStringAtlasKeys() {
        var packs = resources(PackFiles.of(Map.of(
                "items/brick.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"brick"},"components":{"minecraft:icon":42}}}
                    """),
                "items/feather.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"feather"},"components":{"minecraft:icon":"42"}}}
                    """),
                "textures/item_texture.json", bytes("""
                    {"texture_name":"atlas.items","texture_data":{"42":{"textures":"textures/items/custom"}}}
                    """))));
        assertTrue(packs.itemIcon("minecraft:brick", "default").isEmpty());
        assertEquals("textures/items/custom", packs.itemIcon("minecraft:feather", "default").orElseThrow().path(0));
    }

    @Test
    void invalidItemTriggersLeaveTheIconAndValidComponentsAvailable() {
        var pack = resources(PackFiles.of(Map.of("items/tool.json", bytes("""
                {"format_version":"1.26.70","minecraft:item":{"description":{"identifier":"demo:tool"},"components":{
                    "minecraft:icon":"apple","minecraft:cooldown":{"category":"group","duration":3,"type":"release"},
                    "minecraft:use_modifiers":{"movement_modifier":0,"use_duration":0}}}}
                """))));
        var item = pack.items().get("demo:tool");
        assertEquals("apple", item.icon());
        assertNull(item.cooldown());
        assertEquals(new ClientItem.UseModifiers(0, true, 0F), item.useModifiers());
        assertEquals(List.of("items/tool.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void keepsItemIconsWhenIndividualGameplayComponentsFail() {
        var pack = resources(PackFiles.of(Map.of(
                "items/stick.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"minecraft:stick"},"components":{
                        "minecraft:icon":"diamond","minecraft:cooldown":{"duration":2},
                        "minecraft:use_modifiers":{"use_duration":3}}}}
                    """),
                "items/carrot.json", bytes("""
                    {"minecraft:item":{"description":{"identifier":"minecraft:carrot"},"components":{
                        "minecraft:icon":"emerald","minecraft:use_modifiers":{"use_duration":"oops"}}}}
                    """))));
        var stick = pack.items().get("minecraft:stick");
        assertEquals("diamond", stick.icon());
        assertNull(stick.cooldown());
        assertEquals(3F, stick.useModifiers().useDuration());
        var carrot = pack.items().get("minecraft:carrot");
        assertEquals("emerald", carrot.icon());
        assertNull(carrot.useModifiers());
        assertEquals(List.of("items/carrot.json", "items/stick.json"),
                problems.stream().map(PackResources.Problem::path).sorted().toList());
    }

    @Test
    void resolvesReplacementItemsWithoutChangingOtherSessions() {
        var pack = resources(PackFiles.of(Map.of("items/base.json", bytes("""
                {"minecraft:item":{"description":{"identifier":"base"},"components":{"minecraft:icon":"old"}}}
                """))));
        var item = new ClientItem("base", Map.of("default", "new", "charged", "spark"), "item.new",
                true, new ClientItem.Cooldown("group", 1), new ClientItem.UseModifiers(0.5F, true, 2F));
        var replaced = pack.itemsWithOverrides(List.of("minecraft:base"), List.of(item));
        assertEquals("spark", replaced.get("minecraft:base").icons().get("charged"));
        assertEquals(2F, replaced.get("minecraft:base").useModifiers().useDuration());
        assertTrue(pack.itemsWithOverrides(List.of("base"), List.of()).isEmpty());
        assertEquals("old", pack.items().get("minecraft:base").icon());
        assertThrows(UnsupportedOperationException.class, replaced::clear);
    }

    @Test
    void exactBytesTakePrecedenceOverCachedLanguageFallbacks() {
        var entries = new LinkedHashMap<String, byte[]>();
        entries.put("name", new byte[]{1});
        var lookup = LanguageTranslations.lookup(key -> entries.get(LanguageFile.decode(key)));
        byte[] key = bytes("NAME");
        lookup.apply(key)[0] = 9;
        entries.get("name")[0] = 2;
        assertArrayEquals(new byte[]{1}, lookup.apply(key));
        entries.put("NAME", new byte[0]);
        assertArrayEquals(new byte[0], lookup.apply(key));
    }

    @Test
    void separatesRawLanguageLookupFromTranslationAndPreservesEmptyValues() {
        var table = new LanguageTable(Map.of("key", "lower", "Key", "exact", "empty", "", "label", "%s/%s"));
        assertEquals("exact", table.get("Key"));
        assertEquals("lower", table.lookup().apply("KEY"));
        assertEquals("", table.get("EMPTY"));
        assertEquals("Missing", table.get("Missing"));
        assertEquals("%s/%s", table.get("LABEL"));
        assertEquals("5/exact", table.translate("LABEL", 5, "%Key"));
    }

    @Test
    void appliesSamplerAndBlendOverridesAcrossMaterialFiles() {
        var base = PackFiles.of(Map.of("materials/base.material", bytes("""
                {"materials":{"base":{"states":["Blending"],"blendSrc":"One","blendDst":"One",
                  "samplerStates":[{"samplerIndex":0,"textureFilter":"Point"},{"samplerIndex":1,"textureWrap":"Repeat"}]}}}
                """)));
        var overlay = PackFiles.of(Map.of("materials/extra.material", bytes("""
                {"materials":{"glow:base":{"-samplerStates":[1],"+samplerStates":[{"samplerIndex":2,"textureWrap":"Clamp"}]},
                  "opaque:glow":{"-states":["Blending"]}}}
                """)));
        var materials = resources(base, overlay).materials();
        assertTrue(materials.isAdditive("glow"));
        assertFalse(materials.isAdditive("opaque"));
        assertEquals(Map.of(0, new ActorMaterials.Sampler(0, "Point", null),
                2, new ActorMaterials.Sampler(2, null, "Clamp")), materials.samplers("glow"));
        assertTrue(materials.samplers("base").containsKey(1));
    }

    @Test
    void keepsLowerCullingRulesWhenTheOverrideExceedsTheHostLimit() {
        var rule = """
                {"geometry_part":{"bone":"%s"},"direction":"north"}
                """;
        var file = """
                {"format_version":"1.21.80","minecraft:block_culling_rules":{"description":{"identifier":"acme:panel"},"rules":[%s]}}
                """;
        String panel = rule.formatted("panel");
        String both = panel + "," + rule.formatted("lid");
        var pack = resources(PackFiles.of(Map.of("block_culling/base.json", bytes(file.formatted(panel)))),
                PackFiles.of(Map.of("block_culling/extra.json", bytes(file.formatted(both)))));
        assertEquals(1, pack.blockCulling(1).get("acme:panel").rules().size());
        assertEquals("block_culling/extra.json", problems.get(0).path());
        assertEquals(2, pack.blockCulling().get("acme:panel").rules().size());
    }

    @Test
    void readsOnlyRequestedFamiliesAndKeepsLowerItemsAfterInvalidOverrides() {
        var base = PackFiles.of(Map.of("items/base.json", bytes("""
                {"minecraft:item":{"description":{"identifier":"apple"},"components":{"minecraft:icon":"fruit"}}}
                """)));
        var files = new LinkedHashMap<String, byte[]>();
        files.put("items/base.json", bytes("{"));
        files.put("subpacks/hd/textures/item_texture.json", bytes("""
                {"texture_data":{"fruit":{"textures":["normal","gold"]}}}
                """));
        var pack = resources(base, PackFiles.of(files).select("hd"));
        assertEquals("gold", pack.itemTextures().get("fruit").path(1));
        assertTrue(problems.isEmpty());
        assertEquals("fruit", pack.items().get("minecraft:apple").icon());
        assertEquals("normal", pack.itemIcon("apple", "unknown").orElseThrow().path(0));
        assertSame(pack.items(), pack.items());
        assertEquals(List.of("layer1/items/base.json"), problems.stream().map(p -> p.pack() + "/" + p.path()).toList());
    }

    @Test
    void malformedActorOverridesLeaveTheLowerEntityAndItsScriptsIntact() {
        var base = PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"pig",
                 "textures":{"default":"textures/pig"},"scripts":{"initialize":["v.a=1;"]}}}}
                """)));
        for (String invalid : List.of(
                "\"item\":{\"test:hat\":1}", "\"enable_attachables\":1", "\"hide_armor\":\"false\"",
                "\"held_item_ignores_lighting\":null", "\"held_item_scale\":2", "\"particle_emitters\":{\"p\":1}",
                "\"spawn_egg\":{\"texture_index\":\"bad\"}", "\"spawn_egg\":{\"base_color\":1}",
                "\"scripts\":{\"hide_held_items\":1}", "\"scripts\":{\"should_update_effects_offscreen\":[]}",
                "\"queryable_geometry\":null", "\"animations\":{}",
                "\"animation_controllers\":[]", "\"render_controllers\":null",
                "\"particle_effects\":{}", "\"sound_effects\":[]", "\"geometry\":{}", "\"materials\":{}",
                "\"scripts\":{\"initialize\":[]}", "\"scripts\":{\"pre_animation\":\"v.a=1;\"}",
                "\"scripts\":{\"animate\":[{}]}", "\"scripts\":{\"animate\":[{\"a\":1,\"b\":1}]}",
                "\"scripts\":{\"parent_setup\":[\"v.a=2;\"]}", "\"scripts\":{\"variables\":{}}",
                "\"scripts\":{\"variables\":{\"v.a\":\"public\"}}",
                "\"scripts\":{\"variables\":{\"variable.a.b\":\"public\"}}",
                "\"scripts\":{\"variables\":{\"variable.a\":\"private\"}}")) {
            problems.clear();
            var top = PackFiles.of(Map.of("entity/override.json", bytes("""
                    {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"pig",
                     "textures":{"default":"textures/broken"},%s}}}
                    """.formatted(invalid))));
            var actor = resources(base, top).entities().get("minecraft:pig");
            assertNotNull(actor, invalid);
            assertEquals("textures/pig", actor.resources().textures().get("default"), invalid);
            assertEquals(List.of("v.a=1;"), actor.scripts().initialize());
            assertEquals(List.of("entity/override.json"), problems.stream().map(PackResources.Problem::path).toList());
        }
    }

    @Test
    void selectsTheScriptSchemaBeforeChoosingTheWinningActorVersion() {
        String definition = """
                {"format_version":"%s","minecraft:client_entity":{"description":{"identifier":"pig",
                 "min_engine_version":"%s","scripts":{"initialize":%s,"pre_animation":%s,
                 "variables":{"variable._A9":"public","variableXname":"public"}}}}}
                """;
        var files = PackFiles.of(Map.of(
                "entity/legacy.json", bytes(definition.formatted("1.21.130", "1.18.0", "[0]", "[true]")),
                "entity/current.json", bytes(definition.formatted("1.26.0", "1.19.0", "[0]", "[true]"))));
        var selected = resources(files).entities().get("minecraft:pig");
        assertNotNull(selected);
        assertEquals(List.of("0"), selected.scripts().initialize());
        assertEquals(List.of("true"), selected.scripts().preAnimation());
        assertEquals(Map.of("variable._A9", "public", "variableXname", "public"), selected.scripts().variables());
        assertEquals(List.of("entity/current.json"), problems.stream().map(PackResources.Problem::path).toList());
        assertTrue(problems.get(0).cause().getMessage().contains(".scripts.initialize[0]"));
    }

    @Test
    void rawCatalogsSkipMalformedActorOverrides() {
        var base = bytes("""
                {"format_version":"1.10","minecraft:client_entity":{"description":{"identifier":"test:shield",
                 "geometry":{"default":"geometry.shield"}}}}
                """);
        var broken = bytes("""
                {"format_version":"1.10","minecraft:client_entity":{"description":{"identifier":"test:shield",
                 "geometry":{"default":"geometry.broken"},"scripts":{"animate":[]}}}}
                """);
        var lower = PackFiles.of(Map.of("entity/actor.json", base));
        var missingId = bytes("{'minecraft:client_entity':{description:{}}}");
        var invalidVersion = bytes("{'minecraft:client_entity':{description:{identifier:'test:shield',min_engine_version:'bad'}}}");
        var higher = PackFiles.of(Map.of("entity/actor.json", broken, "entity/missing.json", missingId,
                "entity/version.json", invalidVersion, "entity/invalid.json", bytes("{")));
        var catalog = new EntityCatalog(List.of(lower, higher), "1.26.70");
        var expected = PackJson.object(base).getAsJsonObject("minecraft:client_entity");
        assertEquals(expected, catalog.resolve("test:shield"));
        var input = new LibraryInput(List.of(List.of(PackJson.object(base)), List.of(PackJson.object(broken),
                PackJson.object(missingId), PackJson.object(invalidVersion))),
                List.of(), Optional.empty());
        assertEquals(List.of(expected),
                ResourceLibrary.resolve(input, new int[]{1, 26, 70}).actors().stream()
                        .map(doc -> doc.getAsJsonObject("minecraft:client_entity")).toList());
    }

    @Test
    void acceptsTheTwoComponentFormatVersionUsedByTheVanillaTrident() {
        var trident = resources(PackFiles.of(Map.of("attachables/trident.json", bytes("""
                {"format_version":"1.10","minecraft:attachable":{"description":{"identifier":"trident",
                  "scripts":{"animate":["wield"]}}}}
                """)))).attachables().get("minecraft:trident");
        assertEquals("wield", trident.scripts().animates().get(0).name());
        assertTrue(problems.isEmpty());
    }

    @Test
    void inheritedActorScriptsUseTheCaseRulesOfTheFileThatAuthoredThem() {
        var old = bytes("""
                {"format_version":"1.18.10","minecraft:client_entity":{"description":{"identifier":"pig",
                 "scripts":{"initialize":["v.name='HEAD';"],"pre_animation":["v.axis='Y';"],
                 "parent_setup":"v.other='HAT';"}}}}
                """);
        var current = bytes("""
                {"format_version":"1.18.20","minecraft:client_entity":{"description":{"identifier":"pig",
                 "scripts":{"pre_animation":["v.axis='X';"]}}}}
                """);
        var lower = PackFiles.of(Map.of("entity/pig.json", old));
        var higher = PackFiles.of(Map.of("entity/pig.json", current));
        var legacy = resources(lower).entities().get("minecraft:pig").scripts();
        assertEquals(List.of("v.axis='y';"), legacy.preAnimation());
        assertEquals(List.of("v.other='HAT';"), legacy.parentSetup());
        var merged = resources(lower, higher).entities().get("minecraft:pig").scripts();
        assertEquals(List.of("v.name='head';"), merged.initialize());
        assertEquals(List.of("v.axis='X';"), merged.preAnimation());
        assertTrue(problems.isEmpty());
    }

    @Test
    void incompleteLegacyRootPairsAndModernControllerListsCannotOverrideActors() {
        var base = PackFiles.of(Map.of("entity/lower.json", bytes("""
                {"format_version":"1.8.0","minecraft:client_entity":{"description":{"identifier":"pig",
                 "textures":{"default":"textures/pig"}}}}
                """)));
        record Invalid(String version, String fields) {}
        String clips = "\"animations\":{\"a\":\"animation.a\"}";
        String roots = "\"animation_controllers\":[{\"base\":\"controller.animation.base\"}]";
        for (var invalid : List.of(new Invalid("1.8.0", clips), new Invalid("1.8.0", roots),
                new Invalid("1.10.0", clips + "," + roots))) {
            problems.clear();
            var top = PackFiles.of(Map.of("entity/higher.json", bytes("""
                    {"format_version":"%s","minecraft:client_entity":{"description":{"identifier":"pig",
                     "textures":{"default":"wrong"},%s}}}
                    """.formatted(invalid.version(), invalid.fields()))));
            assertEquals("textures/pig", resources(base, top).entities().get("minecraft:pig").resources().textures().get("default"));
            assertEquals(List.of("entity/higher.json"), problems.stream().map(PackResources.Problem::path).toList());
        }
    }

    @Test
    void flattenedSamplePacksUseTheModernRootsOnlyOnce() {
        var files = PackFiles.of(Map.of("entity/creeper.json", bytes("""
                {"format_version":"1.10.0","minecraft:client_entity":{"description":{"identifier":"creeper",
                 "animations":{"head":"controller.animation.head"},"scripts":{"animate":["head"]},
                 "animation_controllers":[{"old":"controller.animation.head"}]}}}
                """)));
        var entity = resources(files).entities().get("minecraft:creeper");
        assertTrue(entity.animationControllers().isEmpty());
        assertEquals("head", entity.scripts().animates().get(0).name());
        assertTrue(problems.isEmpty());
    }

    @Test
    void legacyControllerGroupsKeepEveryAliasAndRejectStringReferences() {
        var files = PackFiles.of(Map.of(
                "entity/good.json", bytes("""
                        {"format_version":"1.8.0","minecraft:client_entity":{"description":{"identifier":"pig",
                         "animations":{"a":"animation.a"},"animation_controllers":[
                           {"base":"controller.animation.base","idle":"controller.animation.idle"}]}}}
                        """),
                "entity/bad.json", bytes("""
                        {"format_version":"1.8.0","minecraft:client_entity":{"description":{"identifier":"cow",
                         "animations":{"a":"animation.a"},"animation_controllers":["controller.animation.idle"]}}}
                        """)));
        var entities = resources(files).entities();
        assertNotNull(entities.get("minecraft:pig"));
        assertEquals(List.of("controller.animation.base", "controller.animation.idle"),
                entities.get("minecraft:pig").animationControllers().stream()
                        .map(BedrockActorData.AnimationController::identifier).toList());
        assertFalse(entities.containsKey("minecraft:cow"));
        assertEquals(List.of("entity/bad.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void legacyScriptsAllowPreAnimationButRequireModernFormatForInitialization() {
        var files = PackFiles.of(Map.of(
                "entity/legacy.json", bytes("""
                        {"format_version":"1.8.0","minecraft:client_entity":{"description":{"identifier":"pig",
                         "scripts":{"pre_animation":["v.a=1;"]}}}}
                        """),
                "entity/new.json", bytes("""
                        {"format_version":"1.8.0","minecraft:client_entity":{"description":{"identifier":"cow",
                         "scripts":{"initialize":["v.a=1;"]}}}}
                        """)));
        var entities = resources(files).entities();
        assertEquals(List.of("v.a=1;"), entities.get("minecraft:pig").scripts().preAnimation());
        assertFalse(entities.containsKey("minecraft:cow"));
        assertEquals(List.of("entity/new.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void modernActorsAcceptHeldItemExpressionsAndSeparateOffscreenFlags() {
        var files = PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"format_version":"1.26.0","minecraft:client_entity":{"description":{"identifier":"pig",
                 "held_item_scale":"q.is_sneaking ? 2 : 1","enable_attachables":true,"spawn_egg":null,
                 "scripts":{"hide_held_items":false,"should_update_bones_and_effects_offscreen":1,
                   "should_update_effects_offscreen":"v.enabled"}}}}
                """)));
        var actor = resources(files).entities().get("minecraft:pig");
        assertTrue(actor.options().enableAttachables());
        assertEquals("false", actor.scripts().hideHeldItems());
        assertEquals("1", actor.scripts().shouldUpdateBonesAndEffectsOffscreen());
        assertEquals("v.enabled", actor.scripts().shouldUpdateEffectsOffscreen());
        assertTrue(problems.isEmpty());
    }

    @Test
    void modernScriptsKeepMultilineScopesAndIgnoreNullScriptGroups() {
        var files = PackFiles.of(Map.of(
                "entity/a.json", bytes("""
                        {"format_version":"1.26.0","minecraft:client_entity":{"description":{"identifier":"pig",
                         "scripts":{"pre_animation":["1 ? {","v.a=2;","};"],"parent_setup":"v.a=3;"}}}}
                        """),
                "entity/b.json", bytes("""
                        {"format_version":"1.26.0","minecraft:client_entity":{"description":{"identifier":"cow","scripts":null}}}
                        """)));
        var entities = resources(files).entities();
        assertEquals(List.of("1 ? {", "v.a=2;", "};"), entities.get("minecraft:pig").scripts().preAnimation());
        assertEquals(List.of("v.a=3;"), entities.get("minecraft:pig").scripts().parentSetup());
        assertEquals(BedrockActorData.Scripts.EMPTY, entities.get("minecraft:cow").scripts());
        assertTrue(problems.isEmpty());
    }

    @Test
    void selectsVersionsBeforeLayeringAliasesAndKeepsSnapshotsIndependent() {
        String actor = """
                {"minecraft:client_entity":{"description":{"identifier":"%s","min_engine_version":"%s","animations":{"%s":"%s"}}}}
                """;
        var pack = resources(PackFiles.of(Map.of(
                "entity/a.json", bytes(actor.formatted("pig", "1.20.0", "walk", "current")),
                "entity/future.json", bytes(actor.formatted("pig", "1.22.0", "walk", "future")),
                "entity/bad.json", bytes(actor.formatted("pig", "bad", "walk", "broken")))),
                PackFiles.of(Map.of("entity/a.json", bytes(actor.formatted("minecraft:pig", "1.8.0", "run", "fast")))));
        assertEquals(Map.of("walk", "current", "run", "fast"), pack.entities().get("minecraft:pig").resources().animations());
        pack.entityDescription("minecraft:pig").remove("animations");
        assertTrue(pack.entityDescription("minecraft:pig").has("animations"));
        assertEquals(List.of("entity/bad.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void mixedGeometryFormatsFollowPackOrderForEntitiesAndInheritedModels() {
        var legacy = PackFiles.of(Map.of("models/entity/base.json", bytes("""
                {"format_version":"1.8.0","geometry.base":{"texturewidth":32,"bones":[]}}
                """)));
        var modern = PackFiles.of(Map.of("models/entity/override.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[
                  {"description":{"identifier":"geometry.base","texture_width":64},"bones":[]}]}
                """)));
        var child = PackFiles.of(Map.of("models/entity/child.json", bytes("""
                {"geometry.child:geometry.base":{}}
                """)));

        var modernOnTop = resources(legacy, modern, child);
        var legacyOnTop = resources(modern, legacy, child);
        for (String id : List.of("geometry.base", "geometry.child")) {
            assertEquals(64F, modernOnTop.entityModel(id).textureSize().getX());
            assertEquals(32F, legacyOnTop.entityModel(id).textureSize().getX());
        }
        assertTrue(problems.isEmpty(), problems::toString);
    }

    @Test
    void resolvesParentsOutsideTheEntityDirectoryWithoutPublishingThemAsEntities() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("models/entity/child.json", bytes("""
                {"geometry.child:geometry.base":{}}
                """));
        files.put("models/base.json", bytes("""
                {"geometry.base":{"texturewidth":64}}
                """));
        var pack = resources(PackFiles.of(files));
        assertEquals(64F, pack.entityModels().get("geometry.child").textureSize().getX());
        assertFalse(pack.entityModels().containsKey("geometry.base"));
        assertTrue(pack.models().containsKey("geometry.base"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void combinesSoundLayersWithoutLosingSurfaceFallbacksOrSilence() {
        var pack = resources(PackFiles.of(Map.of(
                "sounds/sound_definitions.json", bytes("""
                        {"sound_definitions":{"step":{"category":"neutral","sounds":["step"]}}}
                        """),
                "sounds.json", bytes("""
                        {"entity_sounds":{"entities":{"pig":{"events":{"step":{"sound":"walk","volume":[0.2,0.5]}}}}},
                         "individual_event_sounds":{"events":{"hit":"hit"}}}
                        """))), PackFiles.of(Map.of(
                "__brarchive/sounds/sound_definitions.json", bytes("""
                        {"sound_definitions":{"step":{"category":"player","sounds":{"0":{"name":"broken","weight":1e22},"z":"other","a":{"name":"first","weight":3,"stream":true}}}}}
                        """),
                "sounds.json", bytes("""
                        {"interactive_sounds":{"entity_sounds":{"entities":{"minecraft:pig":{"events":{"step":{"grass":"soft"}}}}}},
                         "individual_event_sounds":{"events":{"hit":""}}}
                        """))));
        var sounds = pack.sounds();
        assertTrue(problems.isEmpty(), problems::toString);
        assertEquals("player", sounds.definitions().get("step").category());
        var definition = sounds.definitions().get("step");
        assertTrue(definition.samples(1).isEmpty());
        var first = definition.samples(3).get(0);
        assertEquals("first", first.name());
        assertEquals(3, first.weight());
        assertTrue(first.stream());
        var step = sounds.entities().get("minecraft:pig").get("step");
        assertEquals("soft", step.select("grass").name());
        assertEquals("walk", step.select("stone").name());
        assertEquals(new SoundEvents.Range(0.2F, 0.5F), step.fallback().volume());
        assertEquals(step.fallback(), SoundEvents.Sound.read(step.fallback().toJson()));
        assertTrue(sounds.individual().get("hit").silent());
    }

    @Test
    void searchesEveryLocalizedLayerBeforeFallingBackToEnglish() {
        var pack = resources(PackFiles.of(Map.of("texts/de_DE.lang", bytes("key=Deutsch\nempty=\n"))),
                PackFiles.of(Map.of("texts/en_US.lang", bytes("key=English\nonly=Fallback\nempty=Hidden\n"))));
        var german = pack.language("de_DE");
        assertEquals("Deutsch", german.get("key"));
        assertEquals("Fallback", german.get("only"));
        assertEquals("Hidden", german.get("empty"));
        assertEquals("Fallback", pack.language("fr_FR").get("only"));
        assertFalse(pack.translations("de_DE").containsKey("only"));
    }

    @Test
    void resolvesLanguageAndTextureOverridesByLayerBeforeExtension() {
        var pack = resources(PackFiles.of(Map.of("textures/a.png", bytes("base"),
                "texts/en_US.lang", bytes("key=original\nother=kept\n"))),
                PackFiles.of(Map.of("textures/a.tga", bytes("overlay"),
                        "texts/en_US.lang", bytes("key=changed\n"))));
        assertEquals(Map.of("key", "changed", "other", "kept"), pack.translations("en_US"));
        assertTrue(pack.translations("de_DE").isEmpty());
        assertEquals("textures/a.tga", pack.texture("textures/a").path());
        assertNull(pack.texture("textures/a", (layer, path) -> path.endsWith(".png") ? path : null));
        assertNull(pack.texture("textures/absent"));
    }

    @Test
    void actorArrayItemsResolveOnlyResourceNamesAndDoNotWriteToTheSelectionScope() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig","other":"textures/other"},"materials":{"lit":"entity","dim":"flat"},
                 "render_controllers":["controller.render.pig"]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{"controller.render.pig":{
                 "arrays":{"geometries":{"Array.parts":["Geometry.body","v.side=1;return Geometry.body;"]},
                           "materials":{"Array.parts":["Material.lit","v.side=1;return Material.dim;"]},
                           "textures":{"Array.parts":[" Texture.skin ","v.side=1;return Texture.other;"]}},
                 "geometry":"Array.parts[0]","textures":["Array.parts[v.side??0]"],
                 "materials":[{"*":"(v.side??0)?Material.dim:Array.parts[0]"}]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var selected = context.evaluate(scope, pack.renderControllers(), true, (name, error) -> fail(error)).get(0);
        assertEquals("geometry.pig", selected.geometry());
        assertEquals(List.of("textures/pig"), selected.textures());
        assertEquals("entity", selected.materials().get("*"));
    }

    @Test
    void readOnlyTextureAndLayerSelectorsRunBeforeLightWrites() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig","other":"textures/other"},
                 "render_controllers":["controller.render.pig",{"controller.render.coat":"!(v.lit??0)"}]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{
                  "controller.render.pig":{"geometry":"Geometry.body","light_color_multiplier":"v.lit=1;return 0.5;",
                  "textures":["(v.lit??0) ? Texture.other : Texture.skin"]},
                  "controller.render.coat":{"geometry":"Geometry.body","textures":["Texture.other"]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var selected = context.evaluate(scope, pack.renderControllers(), true, (name, error) -> fail(error));
        assertEquals(2, selected.size());
        assertEquals(List.of("textures/pig"), selected.get(0).textures());
        assertEquals(.5F, selected.get(0).lightMultiplier());
        assertEquals(List.of("textures/other"), selected.get(1).textures());
    }

    @Test
    void shadedActorReadsGeometryThenLightThenTexturesThenMaterials() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig","other":"textures/other"},"materials":{"lit":"entity","dim":"flat"},
                 "render_controllers":["controller.render.pig"]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{"controller.render.pig":{
                 "geometry":"v.stage=1;return Geometry.body;",
                 "light_color_multiplier":"v.stage=v.stage+1;return v.stage;",
                 "textures":["v.stage=v.stage+1;return v.stage==3 ? Texture.skin : Texture.other;"],
                 "materials":[{"*":"v.stage==3 ? Material.lit : Material.dim"}]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var selected = context.evaluate(scope, pack.renderControllers(), true, (name, error) -> fail(error)).get(0);
        assertEquals(2, selected.lightMultiplier());
        assertEquals(List.of("textures/pig"), selected.textures());
        assertEquals("entity", selected.materials().get("*"));
    }

    @Test
    void evaluatesControllerConditionsAndIsolatesGeometryAndTextureArrays() throws Exception {
        var pack = resources(PackFiles.of(Map.of("entity/pig.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"pig","geometry":{"body":"geometry.pig"},
                 "textures":{"skin":"textures/pig"},"scripts":{"pre_animation":["v.enabled = 1;"]},
                 "render_controllers":[{"controller.render.pig":"0"},{"controller.render.pig":"v.enabled"},
                         "controller.render.empty"]}}}
                """), "render_controllers/pig.json", bytes("""
                {"format_version":"1.8.0","render_controllers":{"controller.render.pig":{
                "arrays":{"geometries":{"Array.parts":["Geometry.body"]},"textures":{"Array.parts":["Texture.skin"]}},
                "geometry":"Array.parts[0]","textures":["Array.parts[0]"]},
                "controller.render.empty":{"arrays":{"textures":{"Array.parts":[]}},
                "geometry":"Geometry.body","textures":["Array.parts[0]"]}}}
                """))));
        var scope = Scope.standard();
        var context = new ActorRenderContext(pack.entities().get("minecraft:pig"), new MoLangEngine.CompiledExpressions(), scope);
        var models = context.frame(scope.copy(), pack.renderControllers(), (name, error) -> fail(error));
        assertTrue(problems.isEmpty(), problems::toString);
        assertEquals(List.of(new ActorRenderContext.Model("body_skin", "geometry.pig", "textures/pig")), models);
    }

    @Test
    void preservesAuthoredDisplayFields() {
        var model = new JsonObject();
        var display = new JsonObject();
        var gui = new JsonObject();
        gui.addProperty("custom", true);
        display.add("gui", gui);
        model.add("display", display);
        JavaItemModel.applyDisplayScale(model, 0.5F);
        assertTrue(gui.get("custom").getAsBoolean());
        assertEquals(0.5F, display.getAsJsonObject("fixed").getAsJsonArray("scale").get(2).getAsFloat());
    }

    @Test
    void roundTripsPackKeysWithUnderscoresInTheVersion() {
        String key = "12345678-1234-1234-1234-123456789abc_1.2.3_test";
        assertEquals(key, PackManifest.Id.parse(key).toString());
    }

    @Test
    void defersValueErrorsAndReportsTheWinningLayer() {
        var base = PackFiles.of(Map.of("samples/root.json", bytes("""
                {"format_version":"1.0", "entries":{"one":{"value":4},"two":{"value":2}}}
                """)));
        var overlay = PackFiles.of(Map.of("samples/top.json", bytes("""
                {"format_version":"1.1", "entries":{"one":{},"two":{"value":5}}}
                """)));
        var packs = resources(base, overlay);
        var type = ResourceIndex.Type.<Integer>named("samples/", "entries", in -> in.get("value", JsonCodecs.INT));
        var index = packs.index(type);
        assertEquals(5, index.get("two"));
        assertTrue(problems.isEmpty());
        var first = index.find("one").orElseThrow();
        assertEquals(4, first.value());
        assertEquals("1.0", first.source().formatVersion());
        assertEquals("layer0", first.source().layer().name());
        assertEquals("samples/top.json", problems.get(0).path());
        assertEquals(4, packs.index(type).get("one"));
        assertEquals(1, problems.size());
    }

    @Test
    void bindsAnAnimationAliasWithoutDecodingUnusedClips() {
        var packs = resources(PackFiles.of(Map.of("animations/test.json", bytes("""
                {"animations":{"animation.walk":{"loop":true},"animation.bad":{"bones":false}}}
                """))));
        var graph = packs.animations().bind(Map.of("walk", "animation.walk"));
        assertTrue(graph.resolve("walk", false));
        assertNotNull(graph.resolvedClip("animation.walk"));
        assertTrue(problems.isEmpty());
    }

    @Test
    void resolvesTexturesByLayerThenBedrockExtensionPriority() {
        var base = PackFiles.of(Map.of("a.png", bytes("png"), "a.tga", bytes("tga"), "a.jpg", bytes("jpg")));
        assertEquals("a.tga", resources(base).texture("a").path());
        assertEquals("a.png", resources(base).texture("a.png").path());
        var top = PackFiles.of(Map.of("a.jpeg", bytes("jpeg"), "b.jpg", bytes("short"), "b.jpeg", bytes("long")));
        assertEquals("a.jpeg", resources(base, top).texture("a").path());
        assertEquals("b.jpg", resources(top).texture("b").path());
    }

    @Test
    void selectsFilesByLayerBeforeFormatAndPreservesTheOriginalPath() {
        var packs = resources(PackFiles.of(Map.of("sounds/test.fsb", bytes("base"), "font/glyph_AF.png", bytes("old"))),
                PackFiles.of(Map.of("sounds/test.ogg", bytes("top"), "font/glyph_af.png", bytes("new"))));
        var extensions = List.of("fsb", "ogg");
        assertEquals("sounds/test.ogg", packs.soundFile("sounds/test", extensions).path());
        assertEquals("sounds/test.fsb", packs.soundFile("sounds/test", extensions, layer -> layer.name().equals("layer0")).path());
        assertEquals("font/glyph_af.png", packs.glyphPages().get(175).path());
    }

    @Test
    void requiresAnUnambiguousSkinPackPairAndSubstitutesLiteralArgumentsOnce() {
        var files = new LinkedHashMap<String, byte[]>();
        files.put("wrapped/manifest.json", bytes("{}"));
        files.put("wrapped/skins.json", bytes("{}"));
        assertEquals("wrapped/", SkinPack.root(PackFiles.of(files)));
        files.put("manifest.json", bytes("{}"));
        files.put("skins.json", bytes("{}"));
        assertThrows(IllegalArgumentException.class, () -> SkinPack.root(PackFiles.of(files)));
        assertEquals("5 Alex 5", LanguageTable.format("%2$d %1$s %2", List.of("Alex", "5")));
        assertEquals("B %d B %%3", LanguageTable.format("%%2 %s %d %%3", List.of("%d", "B")));
    }

    @Test
    void acceptsEndCommentsWithoutAllowingASecondDocument() {
        var packs = resources(PackFiles.of(Map.of(
                "textures/terrain_texture.json", bytes("""
                        {"texture_data":{"tile":{"textures":"textures/blocks/test"}}} // end
                        """),
                "biomes_client.json", bytes("""
                        {"biomes":{"default":{"fog_identifier":"demo:blue"}}} /* end */
                        """),
                "textures/flipbook_textures.json", bytes("""
                        [{"atlas_tile":"tile","atlas_index":1,"ticks_per_frame":3,
                          "flipbook_texture":"textures/blocks/strip"}] // end
                        """))));
        assertEquals("textures/blocks/test", packs.terrainTextures().get("tile").path(0));
        assertEquals(List.of("demo:blue"), packs.legacyFog(layer -> true).get("default"));
        assertEquals("textures/blocks/strip", packs.flipbook("tile", 1, 0).path());
        assertNull(packs.flipbook("tile", 1, 1));
        assertTrue(problems.isEmpty());
        assertThrows(RuntimeException.class, () -> PackJson.object("{} // end\n{}"));
    }

    @Test
    void keepsLaterClipsAndReportsMalformedEntries() {
        var packs = resources(PackFiles.of(Map.of("animations/test.json", bytes("""
                {"animations":{"animation.a":{},"bad":false,"animation.b":{}}}
                """))));
        assertEquals(List.of("animation.a", "animation.b"), List.copyOf(packs.animations().clips().values().keySet()));
        assertEquals(1, problems.size());
        assertTrue(problems.get(0).cause().getMessage().contains("bad"));
    }

    @Test
    void translatesEscapedLanguageBytesWithoutCorruptingSupplementaryCharacters() {
        var table = new LanguageTable(LanguageFile.parse(new byte[]{(byte) 0xFE, '=', (byte) 0xFF, '%', 's'}).translations());
        assertEquals("\uDCFF\uD800\uDC80\uDC81", table.translate("\uDCFE", List.of("\uD800\uDC80\uDC81")));
    }

    @Test
    void handlesIndexedAndTranslatedArgumentsInVanillaLanguageFiles() {
        var packs = resources(PackFiles.of(Map.of("texts/en_US.lang", bytes("""
                commands.give.success=Gave %1$s * %2$d to %3$s
                death.attack.mob=%1$s was slain by %2$s
                entity.skeleton.name=Skeleton
                mixed=%s/%1/%2
                """))));
        var language = packs.language("en_US");
        assertEquals("Gave stone * 5 to Alex", language.translate("commands.give.success", List.of("stone", "5", "Alex")));
        assertEquals("Alex was slain by Skeleton", language.translate("death.attack.mob", List.of("Alex", "%entity.skeleton.name")));
        assertEquals("A/B/C", language.translate("mixed", List.of("A", "B", "C")));
    }

    @Test
    void resolvesMixedCaseRootsChildrenAndAnimationFilesWithoutLoadingOtherClips() {
        var packs = resources(PackFiles.of(Map.of(
                "animations/walk.json", bytes("""
                        {"animations":{"animation.Walk":{"animation_length":2},"animation.broken":{"bones":false}}}
                        """),
                "animation_controllers/main.json", bytes("""
                        {"animation_controllers":{"controller.animation.Run":{"states":{"idle":{"animations":["WALK"]}}}}}
                        """))));
        var animations = packs.animations();
        var graph = animations.bind(Map.of("Main", "controller.animation.RUN", "Walk", "animation.walk"));
        assertTrue(graph.resolve("main", false));
        assertNotNull(graph.resolvedController("controller.animation.run"));
        assertEquals(2, graph.resolvedClip("animation.WALK").length());
        assertSame(animations.clips().get("animation.Walk"), graph.resolvedClip("animation.walk"));
        assertEquals(List.of("animation.Walk", "animation.broken"), List.copyOf(animations.clips().names()));
        assertTrue(problems.isEmpty());
    }

    @Test
    void animationCollisionsUseNameOrderWithinEachFileAndPackPriorityAcrossFiles() {
        var base = PackFiles.of(Map.of("animations/base.json", bytes("""
                {"animations":{"animation.walk":{"animation_length":3}}}
                """)));
        var top = PackFiles.of(Map.of("animations/top.json", bytes("""
                {"animations":{"animation.WaLK":{"animation_length":2},"animation.WALK":{"animation_length":1}}}
                """)));
        var animations = resources(base, top).animations();
        var graph = animations.bind(Map.of("Step", "animation.WALK", "STEP", "animation.missing"));
        assertTrue(graph.resolve("STEP", false));
        assertEquals(2, graph.resolvedClip("animation.walk").length());
        assertEquals("animations/top.json", animations.clips().find("animation.walk").orElseThrow().source().path());
        assertEquals(List.of("animation.WaLK"), List.copyOf(animations.clips().names()));
    }

    @Test
    void readsTheLastRenderControllerInDocumentOrderThroughAnyCase() {
        var packs = resources(PackFiles.of(Map.of("render_controllers/parts.json", bytes("""
                {"render_controllers":{"controller.render.part":{"textures":["Texture.first"]},
                                       "CONTROLLER.RENDER.PART":{"textures":["Texture.second"]}}}
                """))));
        var controllers = packs.renderControllers();
        assertEquals(1, controllers.size());
        var part = controllers.get("controller.render.Part");
        assertEquals("CONTROLLER.RENDER.PART", part.identifier());
        assertEquals(List.of("Texture.second"), part.textureExpressions());
    }

    @Test
    void foldedGeometryReferencesKeepTheLastDefinitionAndItsOriginalIdentifier() {
        var lower = PackFiles.of(Map.of("models/entity/base.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[
                  {"description":{"identifier":"geometry.Arm","texture_width":16},"bones":[]}]}
                """)));
        var higher = PackFiles.of(Map.of("models/entity/override.json", bytes("""
                {"format_version":"1.12.0","minecraft:geometry":[
                  {"description":{"identifier":"geometry.ARM","texture_width":32},"bones":[]},
                  {"description":{"identifier":"geometry.aRM","texture_width":64},"bones":[]}]}
                """)));
        var packs = resources(lower, higher);
        var selected = packs.entityModel("GEOMETRY.ARM");
        assertEquals(64, selected.textureSize().getX());
        assertEquals("geometry.aRM", selected.identifier());
        assertSame(selected, packs.model("geometry.Arm"));
        assertSame(selected, packs.entityModels().get("geometry.arm"));
        assertEquals(List.of("geometry.aRM"), List.copyOf(packs.entityModels().keySet()));

        var original = new GeometryCatalog(null, List.of(lower));
        var overlay = new GeometryCatalog(original, List.of(higher));
        assertFalse(overlay.shares("geometry.Arm", original));
        assertEquals(List.of("geometry.aRM"), List.copyOf(overlay.names()));
        var model = overlay.model("geometry.ARM").getAsJsonArray("minecraft:geometry").get(0);
        assertEquals(64, model.getAsJsonObject().getAsJsonObject("description").get("texture_width").getAsInt());
    }

    @Test
    void invalidMixedCaseOverridesFallBackToTheOriginalClipAndReportOnlyOnce() {
        var base = PackFiles.of(Map.of("animations/base.json", bytes("""
                {"animations":{"animation.Walk":{"animation_length":2}}}
                """)));
        var top = PackFiles.of(Map.of("animations/top.json", bytes("""
                {"animations":{"animation.WALK":{"bones":false}}}
                """)));
        var clips = resources(base, top).animations().clips();
        var entry = clips.find("animation.WALK").orElseThrow();
        assertEquals("animations/base.json", entry.source().path());
        assertSame(entry.value(), clips.get("animation.walk"));
        assertEquals(List.of("animation.Walk"), List.copyOf(clips.values().keySet()));
        assertEquals(List.of("animations/top.json"), problems.stream().map(PackResources.Problem::path).toList());
    }

    @Test
    void animationOverridesReplaceEarlierAliasesEvenWhenTheSpellingChanges() {
        var plan = ActorScripts.read(PackJson.object("""
                {"animations":{"Step":"animation.walk","look":"animation.look"}}
                """), Map.of("STEP", "animation.run"));
        assertEquals("animation.run", plan.aliases().get("Step"));
        assertEquals("animation.run", plan.aliases().get("step"));
        assertEquals("animation.look", plan.aliases().get("LOOK"));
        assertEquals(2, plan.aliases().size());

        var files = new LinkedHashMap<String, byte[]>();
        files.put("animation_controllers/a.json", bytes("{animation_controllers:{Mixed:{initial_state:'a'}}}"));
        files.put("animation_controllers/b.json", bytes("{animation_controllers:{MIXED:{initial_state:'b'}}}"));
        var controllers = ActorDefinitions.CONTROLLERS.layer(PackFiles.of(files), false);
        assertEquals(List.of("MIXED"), List.copyOf(controllers.keySet()));
        assertEquals("b", controllers.get("mixed").value().get("initial_state").getAsString());
    }

    @Test
    void actorLayersReplaceMixedCaseAliasesBeforeBindingTheirResources() {
        var base = PackFiles.of(Map.of("entity/low.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"demo:actor",
                  "geometry":{"body":"geometry.low"},"animations":{"idle":"animation.low","walk":"animation.walk"},
                  "textures":{"skin":"textures/low"}}}}
                """)));
        var top = PackFiles.of(Map.of("entity/high.json", bytes("""
                {"minecraft:client_entity":{"description":{"identifier":"demo:actor",
                  "geometry":{"BODY":"geometry.top"},"animations":{"IDLE":"animation.top"},
                  "textures":{"skin":"textures/skin","SKIN":"textures/other"}}}}
                """)));
        var selected = resources(base, top).entities().get("demo:actor").resources();
        assertEquals("animation.top", selected.animations().get("Idle"));
        assertEquals("animation.walk", selected.animations().get("WALK"));
        assertEquals("geometry.top", selected.geometries().get("body"));
        assertEquals("textures/skin", selected.textures().get("SKIN"));
        assertEquals(1, selected.textures().size());
        assertThrows(UnsupportedOperationException.class, () -> selected.textures().entrySet().iterator().next().setValue(""));
    }

    @Test
    void fallsBackToEnglishForMissingSkinLabelsInsideTheSelectedPack() throws Exception {
        var files = PackFiles.of(Map.of(
                "a/manifest.json", bytes("{modules:[{type:'skin_pack'}]}"),
                "a/skins.json", bytes("{localization_name:'crew',skins:[{localization_name:'pilot',texture:'pilot.png'}]}"),
                "a/texts/en_US.lang", bytes("skinpack.crew=Flight crew\nskin.crew.pilot=Captain\n"),
                "a/texts/fr_FR.lang", bytes("skinpack.crew=Équipage\n"),
                "texts/fr_FR.lang", bytes("skin.crew.pilot=Outside\n")));
        var partial = new ClassicSkinPack(files, "fr_FR").catalog();
        assertEquals("Équipage", partial.name());
        assertEquals("Captain", partial.skins().get(0).name());
        var missing = new ClassicSkinPack(files, "de_DE").catalog();
        assertEquals("Flight crew", missing.name());
        assertEquals("Captain", missing.skins().get(0).name());
    }
}
