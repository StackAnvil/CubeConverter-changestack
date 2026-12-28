package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.animation.AnimationController;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ResourceLibraryTest {
    private static JsonObject json(String source) {
        return JsonParser.parseString(source).getAsJsonObject();
    }

    @Test void namedReadersRetainDocumentVersionsAndIgnoreUnselectedBrokenControllers() {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var document = json("""
                {"format_version":"1.18.10","custom":{"entry":{}},
                 "animation_controllers":{"good":{"states":{"idle":{}}},"bad":{"states":{}}}}
                """);
        var version = ResourceLibrary.ResourceSchema.named("custom", in -> in.context().formatVersion());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("actors.json", document))),
                List.of(version));
        document.addProperty("format_version", "1.0.0");
        assertEquals(new FormatVersion(1, 18, 10), library.get(version, "entry").orElseThrow());
        var reader = ResourceLibrary.controllers(new AnimationController.Limits(1, 0, 0, 0));
        assertEquals("idle", library.get(reader, "good").orElseThrow().initial());
        assertEquals("actors.json.states", assertThrows(CodecException.class,
                () -> library.get(reader, "bad")).diagnostic().path());
    }

    @Test void overlaysByFileBeforeResolvingGeometryAndDetachesLookups() {
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1.0.0"), List.of());
        var child = new PackManifest(new PackManifest.Id(new UUID(0, 2), "1.0.0"), List.of(base.id()));
        var low = new ResourceLibrary.Pack(base, Map.of(
                "base.json", json("""
                        {"geometry.base":{"bones":[{"name":"torso"}]}}
                        """),
                "animations.json", json("""
                        {"animations":{"removed":{}}}
                        """)));
        var high = new ResourceLibrary.Pack(child, Map.of(
                "child.json", json("""
                        {"geometry.child:geometry.base":{"bones":[{"name":"head","parent":"torso"}]}}
                        """),
                "animations.json", json("""
                        {"animations":{"new":{"loop":true}}}
                        """)));
        var library = new ResourceLibrary(List.of(high, low));
        assertEquals(2, library.geometry("geometry.child").orElseThrow().bones().size());
        assertTrue(library.find("animations", "removed").isEmpty());
        library.find("animations", "new").orElseThrow().value().remove("loop");
        assertTrue(library.find("animations", "new").orElseThrow().value().has("loop"));
    }

    @Test void mixedSectionsKeepTheirOrderAndVersionWithoutLeakingSiblingModels() {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("multi.json", json("""
                {"format_version":"1.16.0","animations":{"walk":{},"idle":{}},
                 "minecraft:geometry":[{"description":{"identifier":"geometry.a"}},
                                       {"description":{"identifier":"geometry.b"}}],
                 "geometry.c:geometry.a":{}}
                """)))));
        assertEquals(List.of("walk", "idle"), library.names("animations"));
        assertEquals(List.of("geometry.a", "geometry.b", "geometry.c"), library.names("geometry"));
        var model = library.find("geometry", "geometry.b").orElseThrow().value();
        assertEquals(1, model.getAsJsonArray("minecraft:geometry").size());
        assertEquals("1.16.0", model.get("format_version").getAsString());
        assertTrue(library.find("geometry", "geometry.c").orElseThrow().value().has("geometry.c:geometry.a"));
    }

    @Test void invalidGeometryCannotShadowAValidFileWithTheSamePathOrIdentifier() {
        var base = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var child = new PackManifest(new PackManifest.Id(new UUID(0, 2), "1"), List.of(base.id()));
        var low = new ResourceLibrary.Pack(base, Map.of("models/base.json", json("""
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                  "bones":[{"name":"lower"}]}]}
                """)));
        var invalid = json("""
                {"format_version":"1.21.0","minecraft:geometry":[{"description":{"identifier":"geometry.actor"},
                  "bones":[{"name":"upper","locators":{"tip":{"rotation":[0,0,0]}}}]}]}
                """);
        for (String path : List.of("models/base.json", "models/other.json")) {
            var high = new ResourceLibrary.Pack(child, Map.of(path, invalid));
            var library = new ResourceLibrary(List.of(high, low));
            assertEquals("lower", library.geometry("geometry.actor").orElseThrow().bones().get(0).getName());
        }
    }

    @Test void brokenSamplesDoNotBlockMetadataOrTheNextEvent() {
        var catalog = ResourceLibrary.SOUND_ENTRIES.decode(json("""
                {"sound_definitions":{"bad":{"category":"ui","sounds":[{"weight":1e30}]},
                 "good":{"sounds":["sounds/bell"]}}}
                """));
        assertEquals("ui", catalog.get(0).category());
        assertThrows(IllegalArgumentException.class, catalog.get(0)::definition);
        assertEquals("sounds/bell", catalog.get(1).definition().samples().get(0).name());
    }

    @Test void keepsWinningSpellingsAndVersionsWhileResolvingMixedCaseResourceReferences() {
        var low = json("""
                {"format_version":"1.10.0","animation_controllers":{"controller.animation.run":{"states":{"old":{}}}}}
                """);
        var high = json("""
                {"format_version":"1.18.10",
                 "animation_controllers":{"controller.animation.Run":{"states":{"step":{}}},
                                          "controller.animation.RUN":{"states":{"wrong":{}}}},
                 "animations":{"animation.run":{"animation_length":2},"animation.RUN":{"animation_length":1}},
                 "render_controllers":{"controller.render.run":{},"controller.render.RUN":{"geometry":"Geometry.alt"}}}
                """);
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("a.json", low, "b.json", high))));
        assertEquals(List.of("controller.animation.Run"), library.names("animation_controllers"));
        assertEquals("b.json", library.find("animation_controllers", "controller.animation.run").orElseThrow().path());

        var references = List.of("animation.RUN", "controller.animation.run", "controller.render.Run");
        var input = new LibraryInput(List.of(), List.of(low, high), Optional.of(references));
        var resolved = ResourceLibrary.resolve(input, new int[]{1, 26, 70});
        assertEquals(2, resolved.clips().get("animation.RUN").get("animation_length").getAsInt());
        assertEquals("1.18.10", resolved.versions().get("controller.animation.run"));
        assertTrue(resolved.controllers().get("controller.animation.run").getAsJsonObject("states").has("step"));
        assertEquals("Geometry.alt", resolved.renderControllers().get("controller.render.Run").get("geometry").getAsString());
    }

    @Test void actorGeometryFollowsMixedCaseNamesWithoutChangingTheModelId() {
        var manifest = new PackManifest(new PackManifest.Id(new UUID(0, 1), "1"), List.of());
        var document = json("""
                {"minecraft:client_entity":{"description":{"identifier":"demo:actor","geometry":{"DefAULT":"GEOMETRY.BODY"}}},
                 "minecraft:geometry":[{"description":{"identifier":"geometry.Body"},"bones":[]}]}
                """);
        var library = new ResourceLibrary(List.of(new ResourceLibrary.Pack(manifest, Map.of("actor.json", document))));
        assertEquals("geometry.Body", library.actorGeometry("demo:actor", "default").orElseThrow().identifier());
        assertTrue(library.actorGeometry("demo:actor", "other").isEmpty());
    }
}
