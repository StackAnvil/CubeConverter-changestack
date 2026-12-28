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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.MergeSchema;

import java.util.List;

/** Select compatible client entity versions and combine matching definitions in pack order. */
public final class EntityLayers {
    /** Scan bottom to top. Only compatible packs can set the entity version for this stack. */
    static final class PackVersions {
        private final int[] client;
        private int[] target;

        PackVersions(int[] client) {
            this.client = client;
            target = client;
        }

        boolean include(PackFiles<byte[]> files) {
            var manifest = PackManifestReader.manifest(files);
            String minimum = manifest == null ? null : manifest.minimumEngineVersion();
            if (minimum == null) return true;
            var version = engineVersion(new JsonPrimitive(minimum));
            if (EntityVersions.compare(version, client) > 0) return false;
            target = version;
            return true;
        }

        int[] target() { return target; }
    }

    private static final String LEGACY_ROOTS = "animation_controllers";
    private static final MergeSchema<JsonObject> DESCRIPTION = MergeSchema.recursive(EntityLayers::replaceAnimationRoots);
    private final EntityVersions versions;
    private SemanticVersion selected;
    private JsonObject resolved;

    public EntityLayers(int[] target) {
        versions = new EntityVersions(target);
    }

    public void add(Iterable<JsonObject> candidates) {
        var best = versions.select(candidates, EntityLayers::minimumVersion);
        if (best != null) addSelected(best);
    }

    static int[] minimumVersion(JsonObject candidate) {
        return engineVersion(candidate.getAsJsonObject("description").get("min_engine_version"));
    }

    // Only versioned client entity files use semantic version precedence.
    record Definition(JsonObject actor, SemanticVersion minimum) {
        String identifier() { return actor.getAsJsonObject("description").get("identifier").getAsString(); }
    }

    /** Unversioned fragments are partial descriptions supplied by hosts. */
    Definition addPack(List<Definition> pack) {
        if (pack.stream().allMatch(definition -> definition.minimum == null)) {
            var best = versions.select(pack, definition -> minimumVersion(definition.actor));
            if (best != null) addSelected(best.actor);
            return best;
        }

        Definition winner = null;
        for (var definition : pack) {
            var version = definition.minimum == null ? SemanticVersion.BASE : definition.minimum;
            var number = version.number();
            if (!versions.supports(new int[]{number.major(), number.minor(), number.patch()})) continue;
            int order = selected == null ? 1 : version.compareTo(selected);
            if (order < 0) continue;
            if (order > 0) resolved = null;
            selected = version;
            addSelected(definition.actor);
            winner = definition;
        }
        return winner;
    }

    private void addSelected(JsonObject best) {
        var lower = resolved == null ? null : resolved.getAsJsonObject("description");
        var description = mergeDescriptions(lower, best.getAsJsonObject("description"));
        resolved = best.deepCopy();
        resolved.add("description", description);
    }

    public JsonObject result() {
        return resolved == null ? null : resolved.deepCopy();
    }

    public static int[] engineVersion(final JsonElement element) {
        if (element == null) return new int[3];
        var version = BedrockCodecs.ENGINE_VERSION.decode(element);
        return new int[]{version.major(), version.minor(), version.patch()};
    }

    public static JsonObject mergeDescriptions(final JsonObject lower, final JsonObject higher) {
        var merged = DESCRIPTION.merge(lower, higher);
        if (lower == null) return merged;
        // A later pack wins even when its alias sorts before the inherited spelling.
        for (String section : List.of("animations", "textures", "materials", "geometry")) {
            if (higher.get(section) instanceof JsonObject overrides && lower.has(section)) {
                var names = BedrockNames.dictionaryKeys(overrides.keySet());
                merged.getAsJsonObject(section).keySet().removeIf(key ->
                        !overrides.has(key) && names.containsKey(BedrockNames.lowercase(key)));
            }
        }
        return merged;
    }

    private static void replaceAnimationRoots(JsonObject merged, JsonObject higher) {
        // The legacy animation_controllers list and scripts.animate both name the root animations. A layer that lists
        // roots in either form replaces the lower roots in both forms. Otherwise a 1.8.0 vanilla zombie's legacy list
        // survives under the 1.26.10 animate roots, and every humanoid controller runs twice.
        if (higher.has(LEGACY_ROOTS) || higher.get("scripts") instanceof JsonObject scripts && scripts.has("animate")) {
            merged.remove(LEGACY_ROOTS);
            if (merged.get("scripts") instanceof JsonObject inherited) {
                inherited.remove("animate");
            }
        }
    }
}
