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
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.converter.BlockExporter;
import net.pistonmaster.cubeconverter.util.element.Direction;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Rules in authored order. The selected face and the neighbor direction are independent. */
public record BlockCulling(String identifier, List<Rule> rules) {
    public BlockCulling {
        rules = List.copyOf(rules);
    }

    public record Rule(String bone, int cube, Direction face, Direction direction, String condition,
                       boolean cullAgainstFullAndOpaque) {
        public boolean matches(String boneName, int cubeIndex, Direction cubeFace) {
            return bone.equals(boneName) && (cube == -1 || cube == cubeIndex) && (face == null || face == cubeFace);
        }
    }

    public List<Rule> matching(BlockExporter.Source source, Direction face) {
        return rules.stream().filter(rule -> rule.matches(source.bone(), source.cube(), face)).toList();
    }

    private static final SemanticVersion INITIAL = SemanticVersion.release(new FormatVersion(1, 20, 60));
    private static final SemanticVersion CONDITIONS = SemanticVersion.release(new FormatVersion(1, 21, 80));
    private static final JsonDecoder<Integer> NON_NEGATIVE = JsonCodecs.INT.nonNegative();
    private static final JsonDecoder<Integer> INTEGER = input -> {
        if (!(input.value() instanceof JsonPrimitive value) || !value.isNumber() || !value.getAsString().matches("-?[0-9]+"))
            throw input.expected("integer");
        return NON_NEGATIVE.decode(input);
    };
    private static final JsonDecoder<SemanticVersion> VERSION = INTEGER.listOfSize(3)
            .map(parts -> SemanticVersion.release(new FormatVersion(parts.get(0), parts.get(1), parts.get(2))))
            .when(JsonArray.class::isInstance, input -> {
                if (input.value() instanceof JsonPrimitive value && value.isNumber())
                    return SemanticVersion.DECODER.decode(input.withValue(new JsonPrimitive(value.getAsString())));
                return SemanticVersion.DECODER.decode(input);
            });
    private static final Set<String> DOCUMENT_FIELDS = Set.of("format_version", "minecraft:block_culling_rules");
    private static final Set<String> DEFINITION_FIELDS = Set.of("description", "rules");
    private static final Set<String> DESCRIPTION_FIELDS = Set.of("identifier");
    private static final Set<String> PART_FIELDS = Set.of("bone", "cube", "face");
    private static final Set<String> BASIC_FIELDS = Set.of("direction", "geometry_part");
    private static final Set<String> CONDITION_FIELDS = Set.of(
            "direction", "geometry_part", "condition", "cull_against_full_and_opaque");

    private static final JsonDecoder<Direction> DIRECTION = BedrockCodecs.DIRECTION;
    private static final JsonDecoder<String> CONDITION = JsonCodecs.STRING.map(BedrockNames::lowercase).validate(
            Set.of("same_block", "same_block_permutation", "same_culling_layer")::contains,
            "Unknown culling condition");

    private static void fields(JsonInput input, Set<String> allowed) {
        for (String key : input.object().keySet()) {
            if (!allowed.contains(key)) throw input.field(key).expected("supported block culling field");
        }
    }

    private record Part(String bone, int cube, Direction face) {}

    private static void validate(JsonInput entries, List<Rule> rules, SemanticVersion version) {
        var allowed = version.compareTo(CONDITIONS) < 0 ? BASIC_FIELDS : CONDITION_FIELDS;
        var seen = new HashSet<Part>();
        for (int i = 0; i < rules.size(); i++) {
            var entry = entries.index(i);
            var part = entry.field("geometry_part");
            fields(entry, allowed);
            fields(part, PART_FIELDS);
            var rule = rules.get(i);
            if (part.has("cube") != part.has("face")) throw part.expected("a whole bone or both cube and face");
            if (!seen.add(new Part(rule.bone, rule.cube, rule.face))) throw part.expected("a unique geometry part");
        }
    }

    private static JsonDecoder<Rule> rule(JsonDecoder<Integer> cube) {
        return input -> {
            var part = input.field("geometry_part");
            return new Rule(part.get("bone", JsonCodecs.STRING), part.get("cube", cube, -1),
                    part.get("face", DIRECTION, null), input.get("direction", DIRECTION),
                    input.get("condition", CONDITION, null), input.get("cull_against_full_and_opaque", JsonCodecs.BOOLEAN, true));
        };
    }

    public static final JsonDecoder<BlockCulling> DECODER = decoder(Integer.MAX_VALUE);

    /** Decode a file or an unversioned host fragment with a caller-provided rule limit. */
    public static JsonDecoder<BlockCulling> decoder(int maxRules) {
        return decoder(maxRules, false);
    }

    static JsonDecoder<BlockCulling> fileDecoder(int maxRules) {
        return decoder(maxRules, true);
    }

    private static JsonDecoder<BlockCulling> decoder(int maxRules, boolean file) {
        var reader = rule(INTEGER).list(0, maxRules);
        var fragment = rule(NON_NEGATIVE).list(0, maxRules);
        return input -> {
            var inherited = input.context().formatVersion();
            var version = file || input.has("format_version") ? input.get("format_version", VERSION)
                    : inherited == null ? null : SemanticVersion.release(inherited);
            if (version != null && (version.compareTo(INITIAL) < 0 || version.compareTo(CONDITIONS) > 0))
                throw input.field("format_version").expected("block culling format 1.20.60 through 1.21.80");
            var definition = input.field("minecraft:block_culling_rules");
            var description = definition.field("description");
            if (version != null) {
                fields(input, DOCUMENT_FIELDS);
                fields(definition, DEFINITION_FIELDS);
                fields(description, DESCRIPTION_FIELDS);
            }
            var id = description.get("identifier", JsonCodecs.STRING);
            var rules = definition.get("rules", version == null ? fragment : reader);
            // Host fragments without a file version can use independent cube and face filters.
            if (version != null) validate(definition.field("rules"), rules, version);
            return new BlockCulling(id, rules);
        };
    }

    public static BlockCulling read(JsonObject document) { return DECODER.decode(document); }
}
