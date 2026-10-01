package org.cube.converter.model.impl.java;

import com.viaversion.viaversion.libs.gson.JsonObject;
import org.cube.converter.converter.enums.RotationType;
import org.cube.converter.parser.bedrock.geometry.BedrockGeometryParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JavaItemModelTest {

    @Test
    void preservesUntexturedCubesWithoutInventingAnUnresolvedFace() {
        final JsonObject model = convert("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":{}},
            {"origin":[2,0,0],"size":[2,2,2],"uv":{"north":{"uv":[0,0],"uv_size":[2,2]}}}
            """);
        final var elements = model.getAsJsonArray("elements");
        assertEquals(2, elements.size());
        int invisible = 0;
        int renderedFaces = 0;
        for (var element : elements) {
            final JsonObject faces = element.getAsJsonObject().getAsJsonObject("faces");
            if (faces.isEmpty()) invisible++;
            for (var face : faces.entrySet()) {
                renderedFaces++;
                final String texture = face.getValue().getAsJsonObject().get("texture").getAsString();
                assertTrue(texture.startsWith("#"));
                assertTrue(model.getAsJsonObject("textures").has(texture.substring(1)));
            }
        }
        assertEquals(1, invisible);
        assertEquals(1, renderedFaces);
    }

    @Test
    void preservesVisibleBoxFacesAndTheirTextureBindings() {
        final JsonObject model = convert("""
            {"origin":[0,0,0],"size":[2,2,2],"uv":[0,0]}
            """);
        final JsonObject faces = model.getAsJsonArray("elements").get(0).getAsJsonObject().getAsJsonObject("faces");
        assertEquals(6, faces.size());
        for (var face : faces.entrySet()) {
            final String key = face.getValue().getAsJsonObject().get("texture").getAsString().substring(1);
            assertEquals("example:item/actor", model.getAsJsonObject("textures").get(key).getAsString());
        }
    }

    private static JsonObject convert(final String cubes) {
        final String json = """
            {"format_version":"1.12.0","minecraft:geometry":[{
                "description":{"identifier":"geometry.example","texture_width":16,"texture_height":16},
                "bones":[{"name":"root","pivot":[0,0,0],"cubes":[%s]}]
            }]}
            """.formatted(cubes);
        return BedrockGeometryParser.parse(json).get(0).toJavaItemModel("example:item/actor", RotationType.POST_1_21_11).compile();
    }

}
