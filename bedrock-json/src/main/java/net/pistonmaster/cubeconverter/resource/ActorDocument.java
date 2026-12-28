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
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Check each versioned pack file before it can override another actor or inherit its fields. */
public final class ActorDocument {
    private static final FormatVersion LEGACY = new FormatVersion(1, 8, 0);
    private static final FormatVersion SCRIPTS = new FormatVersion(1, 10, 0);
    private static final FormatVersion PRESERVE_CASE = new FormatVersion(1, 18, 20);
    private static final FormatVersion MULTILINE = new FormatVersion(1, 26, 0);
    private static final JsonDecoder<FormatVersion> VERSION = BedrockCodecs.FORMAT_VERSION
            .when(JsonObject.class::isInstance, BedrockCodecs.ENGINE_VERSION);
    // The native schema uses a wildcard for the separator in a public variable name.
    private static final JsonDecoder<String> VARIABLE = JsonCodecs.STRING
            .matching(Pattern.compile("variable.[a-zA-Z_][a-zA-Z0-9_]*"));
    private static final JsonDecoder<String> PUBLIC = JsonCodecs.STRING.validate("public"::equals, "Expected public");
    private static final JsonDecoder<String> EXPRESSION = input -> {
        if (!input.required().isJsonPrimitive()) throw input.expected("Molang expression");
        return input.value().getAsString();
    };
    private static final JsonDecoder<Map<String, String>> ALIASES = JsonCodecs.STRING.nonEmptyMap(Integer.MAX_VALUE);
    private static final List<String> LINES = List.of("initialize", "pre_animation");
    private static final JsonDecoder<List<String>> REFERENCES = EXPRESSION.singletonEntry((name, value) -> name)
            .when(JsonObject.class::isInstance, JsonCodecs.STRING).list(1, Integer.MAX_VALUE);

    private ActorDocument() {}

    /** Decode a single definition without imposing pack validation on host-provided script shorthands. */
    public static JsonInput description(JsonObject document, String section) {
        var root = JsonInput.root(document);
        var actor = root.field(section);
        if (root.has("format_version"))
            actor = actor.withValue(normalize(actor.object(), root.get("format_version", VERSION)));
        return actor.field("description");
    }

    private static JsonObject normalize(JsonObject actor, FormatVersion version) {
        if (!(actor.get("description") instanceof JsonObject description)
                || !(description.get("scripts") instanceof JsonObject scripts)) return actor;
        boolean lowercase = version.compareTo(PRESERVE_CASE) < 0 && (scripts.has("initialize") || scripts.has("pre_animation"));
        // Mojang's flattened sample files retain the legacy list under modern roots from the top layer.
        boolean flattened = version.compareTo(SCRIPTS) >= 0 && scripts.has("animate") && description.has("animation_controllers");
        if (!lowercase && !flattened) return actor;
        var copy = actor.deepCopy();
        var result = copy.getAsJsonObject("description");
        if (flattened) result.remove("animation_controllers");
        if (!lowercase) return copy;
        // An inherited script must keep the case rules of its own file after the versions are merged.
        var target = result.getAsJsonObject("scripts");
        for (String name : LINES) {
            if (target.get(name) instanceof JsonArray lines) {
                for (int i = 0; i < lines.size(); i++) lines.set(i, lowercase(lines.get(i)));
            } else if (target.has(name)) target.add(name, lowercase(target.get(name)));
        }
        return copy;
    }

    private static JsonElement lowercase(JsonElement line) {
        return line instanceof JsonPrimitive p && p.isString()
                ? new JsonPrimitive(p.getAsString().toLowerCase(Locale.ROOT)) : line;
    }

    static EntityLayers.Definition read(JsonObject document, String section) {
        if (!(document.get(section) instanceof JsonObject actor)) return null;
        var root = JsonInput.root(document);
        var description = root.field(section).field("description");
        description.get("identifier", JsonCodecs.STRING);
        // Unversioned inputs include partial descriptions supplied by hosts.
        boolean attachable = section.equals("minecraft:attachable");
        var version = root.get("format_version", VERSION, null);
        SemanticVersion minimum = null;
        if (version == null || attachable) {
            if (description.has("min_engine_version")) description.get("min_engine_version", BedrockCodecs.ENGINE_VERSION);
        } else {
            minimum = version.compareTo(LEGACY) < 0 ? SemanticVersion.BASE
                    : description.get("min_engine_version", SemanticVersion.DECODER, SemanticVersion.BASE);
        }
        if (version != null) {
            validate(description, version, attachable);
            actor = normalize(actor, version);
        }
        return new EntityLayers.Definition(actor, minimum);
    }

    private static void validate(JsonInput description, FormatVersion version, boolean attachable) {
        if (version.compareTo(LEGACY) < 0) return;
        boolean legacy = version.compareTo(SCRIPTS) < 0;
        boolean modern = version.compareTo(MULTILINE) >= 0;
        for (String name : List.of("enable_attachables", "hide_armor", "held_item_ignores_lighting"))
            if (description.has(name)) description.get(name, JsonCodecs.BOOLEAN);
        if (description.has("item")) {
            if (!attachable) throw description.field("item").expected("item bindings on an attachable");
            var item = description.field("item");
            if (item.value().isJsonObject()) EXPRESSION.nonEmptyMap(Integer.MAX_VALUE).decode(item);
            else JsonCodecs.STRING.decode(item);
        }
        if (description.has("held_item_scale")) {
            if (!modern) throw description.field("held_item_scale").expected("actor format 1.26.0 or later");
            description.get("held_item_scale", EXPRESSION);
        }
        if (description.has("spawn_egg") && !description.raw("spawn_egg").isJsonNull()) {
            var egg = description.field("spawn_egg");
            for (String key : egg.object().keySet()) {
                switch (key) {
                    case "base_color", "overlay_color", "texture" -> egg.get(key, JsonCodecs.STRING);
                    case "texture_index" -> egg.get(key, JsonCodecs.FLOAT);
                    default -> throw egg.field(key).expected("spawn egg field");
                }
            }
        }
        for (String name : List.of("materials", "textures", "geometry", "animations",
                "sound_effects", "particle_effects", "particle_emitters"))
            if (description.has(name)) description.get(name, ALIASES);
        if (legacy && description.has("animations") != description.has("animation_controllers"))
            throw description.expected("both animations and animation_controllers for a legacy actor");
        if (!legacy && description.has("animation_controllers")
                && !(description.raw("scripts") instanceof JsonObject scripts && scripts.has("animate")))
            throw description.field("animation_controllers").expected("scripts.animate for a modern actor");
        if (description.has("queryable_geometry")) {
            if (legacy) throw description.field("queryable_geometry").expected("actor format 1.10.0 or later");
            description.get("queryable_geometry", JsonCodecs.STRING);
        }
        description.get("render_controllers",
                legacy ? JsonCodecs.STRING.list(1, Integer.MAX_VALUE) : REFERENCES, List.of());
        description.get("animation_controllers", ALIASES.list(1, Integer.MAX_VALUE), List.of());
        if (!description.has("scripts") || description.raw("scripts").isJsonNull()) return;
        validateScripts(description.field("scripts"), legacy, modern);
    }

    private static void validateScripts(JsonInput scripts, boolean legacy, boolean modern) {
        if (legacy) {
            for (String name : List.of("initialize", "animate", "variables",
                    "should_update_bones_and_effects_offscreen", "should_update_effects_offscreen"))
                if (scripts.has(name)) throw scripts.field(name).expected("actor format 1.10.0 or later");
        }
        if (!modern && scripts.has("hide_held_items"))
            throw scripts.field("hide_held_items").expected("actor format 1.26.0 or later");
        var line = modern ? JsonCodecs.STRING : EXPRESSION;
        for (String name : LINES)
            if (scripts.has(name)) scripts.get(name, line.list(1, Integer.MAX_VALUE));
        scripts.get("animate", REFERENCES, List.of());
        if (scripts.has("variables")) {
            var variables = scripts.field("variables");
            if (variables.object().size() == 0) throw variables.expected("public variable declaration");
            for (String key : variables.object().keySet()) {
                variables.key(key, VARIABLE);
                variables.get(key, PUBLIC);
            }
        }
        for (String name : List.of("parent_setup", "scale", "scaleX", "scaleY", "scaleZ", "scalex", "scaley", "scalez",
                "hide_held_items", "should_update_bones_and_effects_offscreen", "should_update_effects_offscreen"))
            if (scripts.has(name)) scripts.get(name, EXPRESSION);
    }

    static ResourceDocument discovery(String section) {
        return (root, sink) -> {
            var definition = candidate(root.object(), section);
            if (definition != null) sink.add(section, definition.identifier(), definition.actor());
        };
    }

    /** Catalogs without a diagnostic channel skip malformed siblings. */
    static EntityLayers.Definition candidate(JsonObject document, String section) {
        try {
            return read(document, section);
        } catch (CodecException invalid) {
            return null;
        }
    }
}
