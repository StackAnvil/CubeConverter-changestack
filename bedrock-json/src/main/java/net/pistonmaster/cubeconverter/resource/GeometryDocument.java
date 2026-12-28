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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Validate versioned files before indexing any overrides. Keep direct model editing independent of pack rules. */
record GeometryDocument(FormatVersion version, boolean prerelease) {
    private static final FormatVersion MODERN = new FormatVersion(1, 12, 0);
    private static final FormatVersion BINDING = new FormatVersion(1, 16, 0);
    private static final FormatVersion STRICT = new FormatVersion(1, 19, 30);
    private static final FormatVersion ROTATION = new FormatVersion(1, 21, 0);
    private static final FormatVersion SHELF = new FormatVersion(1, 26, 40);
    // The client includes the ASCII range from apostrophe through 9. A colon separates the namespace.
    private static final Pattern IDENTIFIER = Pattern.compile("geometry\\.[a-zA-Z0-9_.'-9]+");
    private static final String COMPONENT = "(0|[1-9][0-9]{0,8})";
    private static final String LABEL = "[a-zA-Z0-9-]+(?:\\.[a-zA-Z0-9-]+)*+";
    private static final Pattern VERSION = Pattern.compile(COMPONENT + "\\." + COMPONENT
            + "(?:\\." + COMPONENT + "(?:-(" + LABEL + "))?(?:\\+" + LABEL + ")?)?");
    private static final Pattern LEADING_ZERO = Pattern.compile("0[0-9]+");
    private static final Set<String> ROOT = Set.of("format_version", "minecraft:geometry");
    private static final Set<String> MODEL = Set.of("description", "cape", "bones", "item_display_transforms");
    private static final Set<String> DISPLAYS = Set.of("gui", "ground", "fixed", "head", "shelf", "embedded",
            "firstperson_righthand", "firstperson_lefthand", "thirdperson_righthand", "thirdperson_lefthand");
    private static final Set<String> DISPLAY = Set.of("translation", "rotation", "scale", "rotation_pivot", "scale_pivot", "fit_to_frame");
    private static final Set<String> DESCRIPTION = Set.of("identifier", "visible_bounds_width", "visible_bounds_height",
            "visible_bounds_offset", "texture_width", "texture_height");
    private static final Set<String> BONE = Set.of("name", "parent", "pivot", "rotation", "mirror", "inflate",
            "debug", "render_group_id", "cubes", "binding", "locators", "poly_mesh", "texture_meshes");
    private static final Set<String> CUBE = Set.of("origin", "size", "rotation", "pivot", "inflate", "mirror", "uv");
    private static final Set<String> LOCATOR = Set.of("offset", "rotation", "ignore_inherited_scale");
    private static final Set<String> POLYGON = Set.of("normalized_uvs", "positions", "normals", "uvs", "polys");
    private static final Set<String> MESH = Set.of("texture", "position", "rotation", "scale", "local_pivot", "use_pixel_depth");
    private static final Set<String> SIDES = Set.of("up", "down", "north", "south", "east", "west");
    private static final Set<String> FACE = Set.of("uv", "uv_size", "material_instance", "uv_rotation");

    private static boolean versioned(JsonObject document) {
        return document.has("minecraft:geometry") && document.has("format_version");
    }

    static JsonObject candidate(JsonObject original, int[] target) {
        if (!versioned(original)) return original;
        var copy = original.deepCopy();
        try {
            prepare(copy, target);
            return copy;
        } catch (CodecException invalid) {
            return null;
        }
    }

    /** Normalize only a private copy. Raw editor inputs can still use shorthand fields. */
    static void prepare(JsonObject document, int[] target) {
        if (document == null) throw new CodecException("$", "Expected geometry document");
        if (!document.has("minecraft:geometry") || (target == null && !versioned(document))) return;
        var root = JsonInput.root(document);
        var field = root.field("format_version");
        var parts = VERSION.matcher(JsonCodecs.STRING.decode(field));
        if (!parts.matches()) throw field.expected("geometry format version");
        boolean prerelease = parts.group(4) != null;
        if (prerelease) {
            for (String id : parts.group(4).split("\\."))
                if (LEADING_ZERO.matcher(id).matches()) throw field.expected("prerelease without leading zeroes");
        }
        var version = new FormatVersion(Integer.parseInt(parts.group(1)), Integer.parseInt(parts.group(2)),
                parts.group(3) == null ? 0 : Integer.parseInt(parts.group(3)));
        var schema = new GeometryDocument(version, prerelease);
        if (!schema.supports(MODERN)) throw field.expected("geometry format 1.12.0 or later");
        if (target != null && version.compareTo(new FormatVersion(target[0], target[1], target[2])) > 0)
            throw field.expected("geometry supported by the target engine");
        document.addProperty("format_version", version.toString());
        schema.fields(root, ROOT);
        var models = root.field("minecraft:geometry");
        for (int i = 0; i < models.array().size(); i++) schema.model(models.index(i));
    }

    private boolean supports(FormatVersion minimum) {
        // A prerelease sorts below the stable version with the same numeric components.
        return version.compareTo(minimum) >= (prerelease ? 1 : 0);
    }

    private boolean strict() { return supports(STRICT); }

    private void fields(JsonInput input, Set<String> allowed) {
        if (!strict()) return;
        for (var key : input.object().keySet())
            if (!allowed.contains(key)) throw input.field(key).expected("known geometry field");
    }

    // Before 1.19.30 the loader skipped optional fields of an unrecognized type.
    private boolean optional(JsonInput input, String key, Class<?> type) {
        var value = input.raw(key);
        if (value == null) return false;
        if (type.isInstance(value)) return true;
        if (strict() && !(value.isJsonNull() && (key.equals("uv") || key.equals("locators"))))
            throw input.field(key).expected(type == JsonArray.class ? "array" : "object");
        input.object().remove(key);
        return false;
    }

    private static void coordinates(JsonInput vector, int length) {
        var axes = vector.array();
        if (length != 0 && axes.size() != length) throw vector.expected(length + " coordinates");
        for (int i = 0; i < axes.size(); i++) {
            var axis = axes.get(i);
            if (axis instanceof JsonPrimitive p && p.isBoolean()) axes.set(i, new JsonPrimitive(p.getAsBoolean() ? 1 : 0));
            else JsonCodecs.FLOAT.decode(vector.index(i));
        }
    }

    private void vector(JsonInput input, String name, int size) {
        if (optional(input, name, JsonArray.class)) coordinates(input.field(name), size);
    }

    private void transform(JsonInput input) {
        vector(input, "pivot", 3);
        vector(input, "rotation", 3);
        number(input, "inflate");
        if (input.has("mirror")) {
            // Mirror checks the JSON type before applying the cube's override.
            if (strict()) input.get("mirror", JsonCodecs.BOOLEAN);
            else if (!(input.raw("mirror") instanceof JsonPrimitive p && p.isBoolean())) input.object().remove("mirror");
        }
    }

    private void number(JsonInput input, String key) {
        if (!input.has(key)) return;
        var value = input.raw(key);
        if (value instanceof JsonPrimitive number && number.isBoolean())
            input.object().addProperty(key, number.getAsBoolean() ? 1 : 0);
        else if (strict() || value instanceof JsonPrimitive p && p.isNumber()) input.get(key, JsonCodecs.FLOAT);
        else input.object().remove(key);
    }

    private int integer(JsonInput input, String key) {
        if (!input.has(key)) return 0;
        var raw = input.raw(key);
        int value;
        if (raw instanceof JsonPrimitive p && p.isNumber()) value = p.getAsInt();
        else if (strict()) throw input.field(key).expected("number");
        else if (raw instanceof JsonPrimitive p && p.isBoolean()) value = p.getAsBoolean() ? 1 : 0;
        else {
            input.object().remove(key);
            return 0;
        }
        input.object().addProperty(key, value);
        return value;
    }

    private void flag(JsonInput input, String key) {
        if (!input.has(key)) return;
        var value = input.raw(key);
        if (value instanceof JsonPrimitive p && p.isBoolean()) return;
        if (strict()) throw input.field(key).expected("boolean");
        boolean enabled = value instanceof JsonArray array ? !array.isEmpty()
                : value instanceof JsonObject object ? object.size() != 0
                : value instanceof JsonPrimitive p && (p.isNumber() ? p.getAsDouble() != 0 : !p.getAsString().isEmpty());
        input.object().addProperty(key, enabled);
    }

    private void model(JsonInput input) {
        fields(input, MODEL);
        if (input.has("item_display_transforms")) {
            if (strict() && !supports(ROTATION))
                throw input.field("item_display_transforms").expected("geometry format 1.21.0 or later");
            if (supports(ROTATION) && !input.raw("item_display_transforms").isJsonNull())
                displays(input.field("item_display_transforms"));
            else input.object().remove("item_display_transforms");
        }
        if (input.has("cape") && !(input.raw("cape") instanceof JsonPrimitive text && text.isString())) {
            if (strict()) throw input.field("cape").expected("string");
            input.object().remove("cape");
        }
        var description = input.field("description");
        fields(description, DESCRIPTION);
        var id = description.get("identifier", JsonCodecs.STRING);
        var name = strict() && id.startsWith("minecraft:") ? id.substring("minecraft:".length()) : id;
        if (!IDENTIFIER.matcher(name).matches()) throw description.field("identifier").expected("geometry identifier");
        integer(description, "texture_width");
        integer(description, "texture_height");
        vector(description, "visible_bounds_offset", 3);
        number(description, "visible_bounds_width");
        number(description, "visible_bounds_height");
        if (!optional(input, "bones", JsonArray.class)) return;
        var bones = input.field("bones");
        for (int i = 0; i < bones.array().size(); i++) bone(bones.index(i));
    }

    private void displays(JsonInput display) {
        fields(display, DISPLAYS);
        if (!supports(SHELF) && display.has("shelf")) throw display.field("shelf").expected("geometry format 1.26.40 or later");
        display.object().entrySet().removeIf(entry -> entry.getValue().isJsonNull());
        for (String key : display.object().keySet()) {
            var transform = display.field(key);
            fields(transform, DISPLAY);
            if (transform.has("fit_to_frame") && !key.equals("gui"))
                throw transform.field("fit_to_frame").expected("GUI display");
            flag(transform, "fit_to_frame");
            for (String name : List.of("rotation", "translation", "scale", "rotation_pivot", "scale_pivot"))
                vector(transform, name, 3);
        }
    }

    private void bone(JsonInput input) {
        fields(input, BONE);
        var name = input.get("name", JsonCodecs.STRING);
        if (!strict()) {
            // The editor can read legacy fields directly. Modern pack files skip them.
            input.object().remove("bind_pose_rotation");
            input.object().remove("reset");
            input.object().remove("neverRender");
            if (!supports(BINDING)) input.object().remove("binding");
        }
        // A false debug flag rejects the entire file, even in the permissive schemas.
        if (input.raw("debug") instanceof JsonPrimitive debug && debug.isBoolean()) {
            if (!debug.getAsBoolean()) throw input.field("debug").expected("true or absent");
        } else if (strict() && input.has("debug")) {
            throw input.field("debug").expected("boolean");
        }
        if (input.has("parent")) {
            var value = input.raw("parent");
            String parent = strict() ? input.get("parent", JsonCodecs.STRING)
                    : value instanceof JsonPrimitive p && !p.isNumber() ? p.getAsString() : "";
            if (parent.isEmpty() || BedrockNames.lowercase(name).equals(BedrockNames.lowercase(parent)))
                input.object().remove("parent");
            else input.object().addProperty("parent", parent);
        }
        if (strict() && input.has("binding") && !input.raw("binding").isJsonPrimitive())
            throw input.field("binding").expected("Molang expression");
        if (integer(input, "render_group_id") < 0)
            throw input.field("render_group_id").expected("non-negative render group");
        transform(input);
        if (optional(input, "locators", JsonObject.class)) {
            var points = input.field("locators");
            for (String key : points.object().keySet()) locator(points.field(key));
        }
        if (input.has("poly_mesh")) polygon(input.field("poly_mesh"));
        if (optional(input, "texture_meshes", JsonArray.class)) {
            var meshes = input.field("texture_meshes");
            if (meshes.array().isEmpty()) throw meshes.expected("non-empty texture mesh list");
            for (int i = 0; i < meshes.array().size(); i++) mesh(meshes.index(i));
        }
        if (optional(input, "cubes", JsonArray.class)) {
            var cubes = input.field("cubes");
            cubes.array().asList().removeIf(JsonElement::isJsonNull);
            for (int i = 0; i < cubes.array().size(); i++) cube(cubes.index(i));
        }
    }

    // Validate the declared shape here. Index bounds depend on the buffers used by the selected model.
    private void polygon(JsonInput mesh) {
        fields(mesh, POLYGON);
        flag(mesh, "normalized_uvs");
        for (String name : List.of("positions", "normals", "uvs")) {
            if (!optional(mesh, name, JsonArray.class)) continue;
            var buffer = mesh.field(name);
            int size = name.equals("uvs") ? 2 : 3;
            for (int i = 0; i < buffer.array().size(); i++) coordinates(buffer.index(i), size);
        }
        var polygons = mesh.field("polys");
        if (!(polygons.value() instanceof JsonArray array)) {
            if (!Set.of("tri_list", "quad_list").contains(JsonCodecs.STRING.decode(polygons)))
                throw polygons.expected("polygon indices, tri_list or quad_list");
            return;
        }
        for (int i = 0; i < array.size(); i++) {
            var face = polygons.index(i);
            int size = face.array().size();
            if (size != 3 && size != 4) throw face.expected("three or four vertices");
            for (int v = 0; v < size; v++) coordinates(face.index(v), 3);
        }
    }

    private void locator(JsonInput point) {
        if (point.value() instanceof JsonArray) {
            coordinates(point, 0);
        } else if (point.value() instanceof JsonObject) {
            fields(point, LOCATOR);
            coordinates(point.field("offset"), 0);
            coordinates(point.field("rotation"), 0);
            flag(point, "ignore_inherited_scale");
        } else if (strict() || point.value().isJsonNull()) {
            throw point.expected("locator vector or object");
        }
    }

    private void mesh(JsonInput input) {
        fields(input, MESH);
        input.get("texture", JsonCodecs.STRING);
        for (String name : List.of("position", "rotation", "scale", "local_pivot")) vector(input, name, 3);
        flag(input, "use_pixel_depth");
    }

    private void cube(JsonInput input) {
        fields(input, CUBE);
        transform(input);
        vector(input, "origin", 3);
        vector(input, "size", 3);
        if (input.raw("uv") instanceof JsonArray) {
            coordinates(input.field("uv"), 2);
            return;
        }
        if (!optional(input, "uv", JsonObject.class)) return;
        var uv = input.field("uv");
        fields(uv, SIDES);
        for (String name : SIDES) {
            if (!uv.has(name)) continue;
            var face = uv.field(name);
            if (!strict() && face.value().isJsonPrimitive()) {
                uv.object().remove(name);
                continue;
            }
            fields(face, FACE);
            coordinates(face.field("uv"), 2);
            vector(face, "uv_size", 2);
            if (strict() && face.has("material_instance")) face.get("material_instance", JsonCodecs.STRING);
            if (face.has("uv_rotation")) {
                if (supports(ROTATION)) face.get("uv_rotation", JsonCodecs.FLOAT);
                else if (strict()) throw face.field("uv_rotation").expected("geometry format 1.21.0 or later");
                else face.object().remove("uv_rotation");
            }
        }
    }
}
