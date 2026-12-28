package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionReader;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.MoLangParser;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.particle.ParticleComponents;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceParityTest {
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    private static PackResources.Layer layer(Map<String, byte[]> files) {
        return new PackResources.Layer("test", PackFiles.of(files));
    }

    @Test void versionedParticleExpressionsSurviveMotionAndFlipbookDecoding() {
        var components = new ParticleComponents(PackJson.object("""
                {"minecraft:particle_motion_dynamic":{"linear_acceleration":[true,{"expression":"v.wind","version":12},false]},
                 "minecraft:particle_appearance_billboard":{"size":[1,1],"uv":{"flipbook":{
                   "base_UV":[{"expression":"v.x","version":12},0],"max_frame":{"expression":"4","version":12}}}}}
                """));
        var wind = new Expression.Script("v.wind", 12);
        assertEquals(List.of(new Expression.Constant(1), wind, new Expression.Constant(0)), components.dynamic().acceleration());
        assertEquals(PackJson.object("{\"expression\":\"v.wind\",\"version\":12}"), ExpressionReader.MOLANG.encode(wind));
        var flipbook = components.billboard().flipbook();
        assertEquals("v.x", flipbook.base().get(0).script());
        assertEquals(12, flipbook.maxFrame().version());
        assertEquals("4", flipbook.maxFrame().script());
        assertThrows(CodecException.class, () -> ExpressionReader.MOLANG.decode(
                PackJson.object("{\"expression\":\"1\",\"version\":32768}")));
    }

    @Test void sourcePackControlsConditionalAndLogicalPrecedence() throws IOException {
        var pack = layer(Map.of("manifest.json", bytes("{\"header\":{\"min_engine_version\":[1,18,0]}}")));
        var legacy = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack(pack.minimumEngineVersion()));
        var intermediate = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack("1.18.10"));
        var modern = new MoLangEngine.CompiledExpressions(MoLangParser.Rules.forPack("1.18.20"));
        var scope = Scope.standard();
        String nested = "1 ? 2 : 3 ? 4 : 5";
        assertEquals(4, legacy.eval(scope, nested).getAsNumber());
        assertEquals(2, intermediate.eval(scope, nested).getAsNumber());
        assertEquals(0, intermediate.eval(scope, "0 && 1 || 1").getAsNumber());
        assertEquals(1, modern.eval(scope, "0 && 1 || 1").getAsNumber());
        legacy.runPreAnimation(scope, List.of("v.result = " + nested + ";"));
        assertEquals(4, modern.eval(scope, "v.result").getAsNumber());
    }

    @Test void materialImagesStayWithTheirDefiningPack() {
        var errors = new ArrayList<PackResources.Problem>();
        var lower = layer(Map.of("textures/a.texture_set.json", bytes("""
                {"format_version":"1.16.100","minecraft:texture_set":{"color":"a","metalness_emissive_roughness":"#ff0080"}}
                """), "textures/a.png", new byte[]{1}));
        var upper = layer(Map.of("textures/a.tga", new byte[]{2}));
        var resources = new PackResources(List.of(lower, upper), "1.26.70", errors::add);
        var set = resources.textureSet("textures/a");
        assertArrayEquals(new byte[]{1}, set.texture((TextureSet.Image) set.definition().color()).bytes());
        assertEquals(new TextureSet.Uniform(List.of(255, 0, 128)), set.definition().metalnessEmissiveRoughness());
        assertTrue(errors.isEmpty());
        var incomplete = layer(Map.of("textures/a.texture_set.json", bytes("""
                {"format_version":"1.16.100","minecraft:texture_set":{"color":"a"}}
                """)));
        resources = new PackResources(List.of(lower, incomplete), "1.26.70", errors::add);
        assertNotNull(resources.textureSets().get("textures/a"));
        assertNull(resources.textureSet("textures/a"));
        assertEquals(1, errors.size());
        assertThrows(CodecException.class, () -> TextureSet.read(PackJson.object("""
                {"format_version":"1.16.100","minecraft:texture_set":{"color":"a","normal":"n","heightmap":"h"}}
                """)));
    }

    @Test void resolvesBiomeReferencesAndKeepsOrderedTimeKeys() {
        var resources = new PackResources(List.of(layer(Map.of(
                "lighting/desert.json", bytes("""
                {"minecraft:lighting_settings":{"description":{"identifier":"test:desert"},
                 "directional_lights":{"orbital":{"sun":{"illuminance":{"1":5,"0":2}}}}}}
                """),
                "sounds/music_definitions.json", bytes("""
                {"desert":{"event_name":"music.desert","min_delay":30,"max_delay":60}}
                """)))), "1.26.70", error -> fail(error.cause()));
        var biome = new ClientBiome("test:sand", PackJson.object("""
                {"minecraft:lighting_identifier":{"lighting_identifier":"test:desert"},
                 "minecraft:grass_appearance":{"color":[255,128,0]},
                 "minecraft:biome_music":{"music_definition":"desert"},
                 "minecraft:ambient_sounds":{"underwater_addition":{"asset":"water","chance":0.1}}}
                """));
        assertEquals(0xff8000, biome.grass().color().rgb());
        assertEquals("water", biome.ambience(true).addition().asset());
        assertEquals("music.desert", resources.musicDefinitions().get(biome.music().definition()).eventName());
        assertEquals(2F, resources.environment(biome).lighting().sun().illuminance().keys().firstEntry().getValue());
    }

    @Test void oldBiomesCopyTheAmbientSoundsUnderwaterAndSupplyTheAdditionChance() {
        var document = PackJson.object("""
                {"format_version":"1.21.110","minecraft:client_biome":{"description":{"identifier":"test:marsh"},
                 "components":{"minecraft:ambient_sounds":{"loop":"rain","mood":"wind","addition":"frog"}}}}
                """);
        var biome = ClientBiome.read(document);
        var sounds = new ClientBiome.Ambience("rain", "wind", new ClientBiome.Addition("frog", 0.0111F));
        assertEquals(sounds, biome.ambience(false));
        assertEquals(sounds, biome.ambience(true));
        assertEquals("frog", biome.components().getAsJsonObject("minecraft:ambient_sounds").get("addition").getAsString());
    }

    @Test void modernBiomesUseSeparateUnderwaterSoundsAndFallBackPastInvalidOverrides() {
        var valid = layer(Map.of("biomes/marsh.client_biome.json", bytes("""
                {"format_version":"1.21.120","minecraft:client_biome":{"description":{"identifier":"test:marsh"},
                 "components":{"minecraft:ambient_sounds":{"loop":"rain","underwater_mood":"cave",
                  "addition":{"asset":"frog","chance":0.1},"underwater_addition":{"asset":"fish","chance":0.2}}}}}
                """)));
        var broken = layer(Map.of("biomes/first.client_biome.json", bytes("""
                {"format_version":"1.21.120","minecraft:client_biome":{"description":{"identifier":"test:marsh"},
                 "components":{"minecraft:ambient_sounds":{"underwater_addition":"fish"}}}}
                """)));
        var missing = layer(Map.of("biomes/last.client_biome.json", bytes("""
                {"format_version":"1.21.120","minecraft:client_biome":{"description":{"identifier":"test:marsh"}}}
                """)));
        var errors = new ArrayList<PackResources.Problem>();
        var pack = new PackResources(List.of(valid, broken, missing), "1.26.70", errors::add);
        var biome = pack.biomes().get("test:marsh");
        assertEquals(new ClientBiome.Ambience("rain", null, new ClientBiome.Addition("frog", 0.1F)), biome.ambience(false));
        assertEquals(new ClientBiome.Ambience(null, "cave", new ClientBiome.Addition("fish", 0.2F)), biome.ambience(true));
        assertEquals(2, errors.size());
    }

    @Test void clientBiomeQueriesUseTheComponentSetFromTheFileVersion() {
        String biome = """
                {"format_version":"%s","minecraft:client_biome":{"description":{"identifier":"test:forest"},
                 "components":{"minecraft:grass_appearance":{"color":"#12cccc","grass_is_shaded":true},
                  "minecraft:biome_music":{"music_definition":"forest","volume_multiplier":0.5,"underwater_music":true},
                  "minecraft:water_identifier":{"water_identifier":"test:water"},
                  "minecraft:precipitation":{"blue_spores":0.75},
                  "minecraft:cubemap_identifier":{"cubemap_identifier":"test:sky"}}}}
                """;
        var first = ClientBiome.read(PackJson.object(biome.formatted("1.21.40")));
        assertEquals(new ClientBiome.Music(null, 0.5F, false), first.music());
        assertNull(first.waterIdentifier());
        var water = ClientBiome.read(PackJson.object(biome.formatted("1.21.70")));
        assertEquals("test:water", water.waterIdentifier());
        assertEquals("forest", water.music().definition());
        assertFalse(water.grass().shaded());
        var grass = ClientBiome.read(PackJson.object(biome.formatted("1.21.100")));
        assertTrue(grass.grass().shaded());
        assertFalse(grass.music().underwaterMusic());
        assertEquals(0F, grass.precipitation().blueSpores());
        var spores = ClientBiome.read(PackJson.object(biome.formatted("1.21.110")));
        assertTrue(spores.music().underwaterMusic());
        assertEquals(0.75F, spores.precipitation().blueSpores());
        assertNull(spores.cubemapIdentifier());
        assertEquals("test:sky", ClientBiome.read(PackJson.object(biome.formatted("1.21.130"))).cubemapIdentifier());
    }

    @Test void legacySubpacksDefaultToTheLastDeclaredFolder() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"format_version":2,"subpacks":[{"folder_name":"first","memory_tier":1},
                                                {"folder_name":"last","memory_tier":0}]}
                """));
        assertEquals("last", doc.preferredSubpack(5).folder());
    }

    @Test void serverSelectionOverridesAutomaticSubpacksAndLegacyTiersTakePrecedence() {
        var files = PackFiles.of(Map.of("manifest.json", """
                {"format_version":2,"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                 "subpacks":[{"folder_name":"one","memory_tier":1,"memory_performance_tier":1},
                             {"folder_name":"two","memory_tier":1,"memory_performance_tier":0}]}
                """, "label", "base", "subpacks/one/label", "first", "subpacks/two/label", "second"));
        var pack = BedrockResourcePack.open(files, PackJson::object);
        assertEquals("second", pack.selectForDevice("", 4).get("label"));
        assertEquals("second", pack.selectForDevice("ghost", 4).get("label"));
        assertEquals("first", pack.selectForDevice("one", 4).get("label"));
        assertEquals("base", pack.selectOrBase("").get("label"));
    }

    @Test void automaticSelectionUsesTheHighestSupportedTierUnlessTheServerNamesAFolder() {
        var files = PackFiles.of(Map.of("manifest.json", """
                {"format_version":2,"header":{"uuid":"00000000-0000-0000-0000-000000000001","version":[1,0,0]},
                 "subpacks":[{"folder_name":"one","memory_performance_tier":1},
                             {"folder_name":"two","memory_performance_tier":0}]}
                """));
        var pack = BedrockResourcePack.open(files, PackJson::object);
        assertEquals("one", pack.selectForDevice("", 4).selectedSubpack());
        assertEquals("one", pack.selectForDevice("ghost", 4).selectedSubpack());
        assertEquals("two", pack.selectForDevice("two", 4).selectedSubpack());
        assertEquals("two", pack.selectForDevice("", 0).selectedSubpack());
    }

    @Test void performanceTiersDoNotOverwriteLegacyTiers() {
        var doc = PackManifestReader.DOCUMENT.decode(PackJson.object("""
                {"format_version":3,"settings":[{"type":"toggle","name":"demo:enabled","text":"Enable","default":true}],
                 "subpacks":[{"name":"First","folder_name":"first","memory_performance_tier":4},
                             {"name":"HQ","folder_name":"hq","memory_performance_tier":4},
                             {"name":"Low","folder_name":"low","memory_performance_tier":1}]}
                """));
        assertEquals("low", doc.preferredSubpack(3).folder());
        assertEquals("hq", doc.preferredSubpack(5).folder());
        assertNull(doc.preferredSubpack(5).memoryTier());
        assertTrue(((PackManifestReader.Toggle) doc.settings().get(0)).defaultValue());
    }

    @Test void keepsAtlasAndSoundMetadataSeparateFromSampleProperties() {
        var atlas = TextureAtlas.read(PackJson.object("""
                {"texture_name":"atlas.terrain","num_mip_levels":4,"padding":8,
                 "texture_data":{"flowing_lava":{"quad":1,"textures":"textures/blocks/lava_flow"}}}
                """));
        assertEquals(4, atlas.mipLevels());
        assertEquals(8, atlas.padding());
        assertEquals(1, atlas.tiles().get("flowing_lava").quad());
        var sound = SoundDefinition.read(PackJson.object("""
                {"category":"neutral","pitch":0.5,"sounds":[{"name":"example","pitch":1.5}]}
                """));
        assertEquals(.5F, sound.pitch());
        assertEquals(1.5F, sound.samples().get(0).pitch());
    }

    @Test void readsBothOffsetFormsAndDefaultCompanionBoundaries() {
        var components = AtomicEntityComponents.DECODER.decode(PackJson.object("""
                {"minecraft:companion_block_avoidance":{"backup_anchor_offsets":[[1,0,0],{"x":1}]},
                 "minecraft:companion_block_clipping":{}}
                """));
        var anchors = components.avoidance().backupAnchors();
        assertEquals(anchors.get(0), anchors.get(1));
        assertEquals(.5F, components.clipping().hide().margin());
        assertEquals(2F, components.clipping().minHidden());
    }

    private static JsonObject cullingFile() {
        return PackJson.object("""
                {"format_version":"1.21.80","minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"south","geometry_part":{"bone":"panel"}}]}}
                """);
    }

    @Test void modernCullingConditionsAreCaseInsensitive() {
        var file = PackJson.object("""
                {"format_version":"1.21.80","minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"SOUTH","geometry_part":{"bone":"panel"},"condition":"SAME_BLOCK"}]}}
                """);
        assertEquals("same_block", BlockCulling.read(file).rules().get(0).condition());
        file.addProperty("format_version", "1.21.80-beta");
        assertThrows(CodecException.class, () -> BlockCulling.read(file));
        file.addProperty("format_version", "1.21.80+test");
        assertEquals("same_block", BlockCulling.read(file).rules().get(0).condition());
    }

    @Test void anInvalidCullingFileCannotOverrideLowerRules() {
        var baseDoc = cullingFile();
        var base = layer(Map.of("block_culling/base.json", bytes(baseDoc.toString())));
        var doc = cullingFile();
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        rule.getAsJsonObject("geometry_part").addProperty("bone", "override");
        doc.remove("format_version");
        assertEquals("override", BlockCulling.read(doc).rules().get(0).bone());
        String fragment = doc.toString();
        doc.addProperty("format_version", "1.20.60");
        rule.addProperty("condition", "same_block");
        String condition = doc.toString();
        rule.remove("condition");
        rule.addProperty("cull_against_full_and_opaque", false);
        for (String invalid : List.of(fragment, condition, doc.toString())) {
            var top = layer(Map.of("block_culling/top.json", bytes(invalid)));
            var problems = new ArrayList<PackResources.Problem>();
            var pack = new PackResources(List.of(base, top), "1.26.70", problems::add);
            assertEquals("panel", pack.blockCulling().get("demo:block").rules().get(0).bone(), invalid);
            assertEquals(List.of("block_culling/top.json"), problems.stream().map(PackResources.Problem::path).toList());
        }
    }

    @Test void versionedCullingSelectsAWholeBoneOrACompleteCubeFace() {
        var doc = PackJson.object("""
                {"format_version":"1.21.80","minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"south","geometry_part":{"bone":"panel","cube":0,"face":"north"}}]}}
                """);
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        var part = rule.getAsJsonObject("geometry_part");
        assertEquals(0, BlockCulling.read(doc).rules().get(0).cube());
        part.remove("face");
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
        part.remove("cube");
        assertEquals(-1, BlockCulling.read(doc).rules().get(0).cube());
        part.addProperty("face", "north");
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
    }

    @Test void cubeIndicesRequireAnIntegerTokenEvenWhenTheValueIsIntegral() {
        var doc = cullingFile();
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        var part = rule.getAsJsonObject("geometry_part");
        part.addProperty("face", "north");
        for (String token : List.of("0.0", "0e0", "2e0")) {
            part.add("cube", JsonParser.parseString(token));
            assertThrows(CodecException.class, () -> BlockCulling.read(doc), token);
        }
        part.addProperty("cube", 0);
        assertEquals(0, BlockCulling.read(doc).rules().get(0).cube());
    }

    @Test void cullingRejectsVersionsOutsideTheSupportedSchemaRange() {
        var doc = cullingFile();
        doc.addProperty("format_version", "1.21.79");
        assertEquals("panel", BlockCulling.read(doc).rules().get(0).bone());
        for (String version : List.of("1.20.59", "1.20.60-alpha", "1.21.080", "1.21.80-beta.01", "1.21.81", "1.26.70")) {
            doc.addProperty("format_version", version);
            assertThrows(CodecException.class, () -> BlockCulling.read(doc), version);
        }
    }

    @Test void cullingFilesAcceptShortVersionsAndVersionSuffixes() {
        var doc = cullingFile();
        doc.add("format_version", JsonParser.parseString("[1,21,80]"));
        assertEquals(1, BlockCulling.read(doc).rules().size());
        for (String version : List.of("1.21", "1.21.80-beta", "1.21.80+test")) {
            doc.addProperty("format_version", version);
            assertEquals(1, BlockCulling.read(doc).rules().size(), version);
        }
        doc.addProperty("format_version", 1.21);
        assertEquals(1, BlockCulling.read(doc).rules().size());
    }

    @Test void cullingVersionsRequireIntegerTuplesOrValidSemanticVersions() {
        var doc = cullingFile();
        var invalid = PackJson.object("""
                {"object":{"major":1,"minor":21,"patch":80},"decimal":[1,21,80.0],"string":[1,"21",80],
                 "trailingZero":1.210,"exponent":1.21e0,"short":[1,21],"suffix":"1.21-beta","build":"1.21+test"}
                """);
        for (var entry : invalid.entrySet()) {
            doc.add("format_version", entry.getValue());
            assertThrows(CodecException.class, () -> BlockCulling.read(doc), entry.getKey());
        }
    }

    @Test void libraryChecksTheCullingVersionWhenReadingSelectedRules() {
        var doc = cullingFile();
        doc.remove("format_version");
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var pack = new ResourceLibrary.Pack(manifest, Map.of("block_culling/panel.json", doc));
        var library = new ResourceLibrary(List.of(pack));
        assertEquals(List.of("demo:block"), library.names("minecraft:block_culling_rules"));
        var error = assertThrows(CodecException.class, () -> library.get(ResourceLibrary.CULLING, "demo:block"));
        assertEquals("block_culling/panel.json.format_version", error.diagnostic().path());
    }

    @Test void unsupportedCullingFieldsRejectTheFileAtEveryLevel() {
        var doc = cullingFile();
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        var definition = doc.getAsJsonObject("minecraft:block_culling_rules");
        for (var object : List.of(doc, definition, definition.getAsJsonObject("description"), rule,
                rule.getAsJsonObject("geometry_part"))) {
            object.addProperty("custom", true);
            assertThrows(CodecException.class, () -> BlockCulling.read(doc));
            object.remove("custom");
        }
    }

    @Test void duplicateCullingPartsConflictEvenWhenTheirNeighborDirectionsDiffer() {
        var doc = PackJson.object("""
                {"format_version":"1.21.80","minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"south","geometry_part":{"bone":"panel","cube":0,"face":"north"}},
                          {"direction":"west","geometry_part":{"bone":"panel","cube":0,"face":"north"}}]}}
                """);
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
        var rules = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules");
        var second = rules.get(1).getAsJsonObject().getAsJsonObject("geometry_part");
        second.addProperty("face", "south");
        assertEquals(2, BlockCulling.read(doc).rules().size());
        second.addProperty("face", "north");
        second.addProperty("bone", "PANEL");
        assertEquals(2, BlockCulling.read(doc).rules().size());
    }

    @Test void distinguishesAbsentCubeFromInvalidAuthoredIndices() {
        JsonObject doc = PackJson.object("""
                {"minecraft:block_culling_rules":{"description":{"identifier":"demo:block"},
                 "rules":[{"direction":"up","geometry_part":{"bone":"root"}}]}}
                """);
        assertEquals(-1, BlockCulling.read(doc).rules().get(0).cube());
        var rule = doc.getAsJsonObject("minecraft:block_culling_rules").getAsJsonArray("rules").get(0).getAsJsonObject();
        rule.addProperty("condition", "unknown");
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
        rule.addProperty("condition", "same_block_permutation");
        rule.getAsJsonObject("geometry_part").addProperty("cube", -1);
        assertThrows(CodecException.class, () -> BlockCulling.read(doc));
    }

    @Test void textureSetsRejectCompetingMaterialLayers() {
        assertThrows(CodecException.class, () -> TextureSet.read(PackJson.object("""
                {"format_version":"1.21.30","minecraft:texture_set":{"color":"a",
                 "metalness_emissive_roughness":"mer","metalness_emissive_roughness_subsurface":"mers"}}
                """)));
    }

    @Test void textureImageNamesResolveRelativeToTheDefinitionEvenWithATexturesPrefix() {
        var pack = layer(Map.of("textures/entity/cyan.png", new byte[]{1},
                "textures/entity/textures/entity/cyan.png", new byte[]{2}));
        var image = new TextureSet.Image("textures/entity/cyan");
        var set = new TextureSet.Resolved(new TextureSet(image, null, null, null, null), pack,
                "textures/entity/test.texture_set.json");
        assertArrayEquals(new byte[]{2}, set.texture(image).bytes());
        assertArrayEquals(new byte[]{2}, set.texture(new TextureSet.Image("//textures\\entity///cyan/")).bytes());
        assertArrayEquals(new byte[]{1}, set.texture(new TextureSet.Image("/cyan.png")).bytes());
        assertThrows(IllegalArgumentException.class, () -> set.texture(new TextureSet.Image("cyan//")));
        assertThrows(IllegalArgumentException.class, () -> set.texture(new TextureSet.Image("./cyan")));
        assertThrows(IllegalArgumentException.class, () -> set.texture(new TextureSet.Image("../entity/cyan")));
    }

    @Test void materialFilesRequireARegisteredFormatAndItsSupportedLayers() {
        for (String document : List.of(
                "{\"minecraft:texture_set\":{\"color\":\"a\"}}",
                """
                {"format_version":"1.21.30","extra":{},"minecraft:texture_set":{"color":"a"}}
                """,
                """
                {"format_version":"1.21.31","minecraft:texture_set":{"color":"a"}}
                """,
                """
                {"format_version":"1.16.100","minecraft:texture_set":{
                  "color":"a","metalness_emissive_roughness_subsurface":"mers"}}
                """,
                """
                {"format_version":"1.21.30","minecraft:texture_set":{"color":"a","extra":"unknown"}}
                """,
                """
                {"format_version":"1.21.30","minecraft:texture_set":{"color":"a","heightmap":3}}
                """)) {
            assertThrows(CodecException.class, () -> TextureSet.read(PackJson.object(document)), document);
        }
    }

    @Test void materialChannelsClampNumbersAndKeepSingleChannelImageNames() {
        var set = TextureSet.read(PackJson.object("""
                {"format_version":"1.21.30","minecraft:texture_set":{
                  "color":[-1,300,255,255],"heightmap":"height","metalness_emissive_roughness_subsurface":"surface"}}
                """));
        assertEquals(new TextureSet.Uniform(List.of(0, 255, 255, 255)), set.color());
        assertEquals(new TextureSet.Image("height"), set.heightmap());
        assertEquals(new TextureSet.Image("surface"), set.metalnessEmissiveRoughnessSubsurface());
    }

    @Test void fourChannelMaterialHexMovesTheLeadingChannelToTheEnd() {
        var set = TextureSet.read(PackJson.object("""
                {"format_version":"1.21.30","minecraft:texture_set":{
                  "color":[0,1,2,3],"metalness_emissive_roughness_subsurface":"#04010203"}}
                """));
        assertEquals(new TextureSet.Uniform(List.of(1, 2, 3, 4)), set.metalnessEmissiveRoughnessSubsurface());
    }

    @Test void materialChannelsDistinguishIntegerAndFloatingPointTokens() {
        var set = TextureSet.read(PackJson.object("""
                {"format_version":"1.21.30","minecraft:texture_set":{
                  "color":[20,20.0,0.5,-0.5],"metalness_emissive_roughness":[true,false,128]}}
                """));
        assertEquals(new TextureSet.Uniform(List.of(20, 255, 255, 255)), set.color());
        assertEquals(new TextureSet.Uniform(List.of(1, 0, 128)), set.metalnessEmissiveRoughness());
    }

    @Test void waterSettingsUseTheWaveAndCausticFieldsOfTheAuthoredVersion() {
        String water = """
                {"format_version":"%1$s","minecraft:water_settings":{"description":{"identifier":"test:water_%2$d"},
                 "waves":{"direction_increment":80,"sampleWidth":0.25},"biome_water_color_contribution":0.75,
                 "caustics":{"enabled":false,"texture":"textures/water/rays"}}}
                """;
        var files = layer(Map.of(
                "water/a.json", bytes(water.formatted("1.21.40", 1)),
                "water/b.json", bytes(water.formatted("1.21.80", 2)),
                "water/c.json", bytes(water.formatted("1.21.120", 3)),
                "water/d.json", bytes(water.formatted("1.26.0", 4))));
        var index = new PackResources(List.of(files), "1.26.70", error -> fail(error.cause()))
                .index(EnvironmentSettings.WATER);
        var original = index.get("test:water_1");
        assertNull(original.caustics().enabled());
        assertNull(original.waves().directionIncrement());
        assertEquals(0.25F, original.waves().sampleWidth());
        var rays = index.get("test:water_2");
        assertEquals(false, rays.caustics().enabled());
        assertEquals("textures/water/rays", rays.caustics().texture());
        assertEquals(80F, rays.waves().directionIncrement());
        assertEquals(0.25F, rays.waves().sampleWidth());
        var updated = index.get("test:water_3");
        assertNull(updated.waves().sampleWidth());
        assertNull(updated.biomeWaterColorContribution());
        assertEquals(0.75F, index.get("test:water_4").biomeWaterColorContribution());
    }

    @Test void colorGradingKeepsEachLuminanceBoundaryAndVersionsTemperature() {
        String settings = """
                {"format_version":"%1$s","minecraft:color_grading_settings":{"description":{"identifier":"test:%2$s"},
                 "color_grading":{"shadows":{"enabled":false,"shadowsMax":0.6},
                                  "midtones":{"contrast":[1,2,3]},
                                  "highlights":{"enabled":true,"highlightsMin":2},
                                  "temperature":{"enabled":true,"temperature":6500}}}}
                """;
        var files = layer(Map.of("color_grading/a.json", bytes(settings.formatted("1.21.40", "old")),
                "color_grading/b.json", bytes(settings.formatted("1.21.90", "new"))));
        var index = new PackResources(List.of(files), "1.26.70", error -> fail(error.cause()))
                .index(EnvironmentSettings.COLOR_GRADING);
        var grade = index.get("test:old");
        assertEquals(false, grade.shadows().enabled());
        assertEquals(0.6F, grade.shadows().luminanceThreshold());
        assertEquals(List.of(1F, 2F, 3F), grade.midtones().contrast());
        assertNull(grade.midtones().luminanceThreshold());
        assertEquals(true, grade.highlights().enabled());
        assertEquals(2F, grade.highlights().luminanceThreshold());
        assertNull(grade.temperature().enabled());
        assertEquals(6500F, index.get("test:new").temperature().temperature());
    }
}
