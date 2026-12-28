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
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Map;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Keep authored components intact and interpret them using their document's format version. */
public record ClientBiome(String identifier, JsonObject components, FormatVersion formatVersion) {
    private static final FormatVersion V1_21_70 = new FormatVersion(1, 21, 70);
    private static final FormatVersion V1_21_100 = new FormatVersion(1, 21, 100);
    private static final FormatVersion V1_21_110 = new FormatVersion(1, 21, 110);
    private static final FormatVersion V1_21_120 = new FormatVersion(1, 21, 120);
    private static final FormatVersion V1_21_130 = new FormatVersion(1, 21, 130);

    /** Host-provided components without a version use the current schema. */
    public ClientBiome(String identifier, JsonObject components) {
        this(identifier, components, null);
    }

    private boolean supports(FormatVersion since) {
        return formatVersion == null || formatVersion.compareTo(since) >= 0;
    }

    public static final JsonDecoder<ClientBiome> DECODER = JsonDecoder.of(input -> {
        var biome = input.field("minecraft:client_biome");
        var version = input.get("format_version", BedrockCodecs.FORMAT_VERSION, input.context().formatVersion());
        var components = version == null ? biome.objectOrEmpty("components") : biome.field("components");
        var result = new ClientBiome(biome.field("description").get("identifier", STRING), components.object(), version);
        // Reject malformed sound overrides before a resource index selects this file.
        if (components.has("minecraft:ambient_sounds")) {
            var sounds = components.field("minecraft:ambient_sounds");
            result.ambience(sounds, false);
            if (result.supports(V1_21_120)) result.ambience(sounds, true);
        }
        return result;
    });

    public static ClientBiome read(JsonObject document) { return DECODER.decode(document); }

    private JsonInput component(String name) { return JsonInput.root(components).objectOrEmpty(name); }

    public String fogIdentifier() { return component("minecraft:fog_appearance").text("fog_identifier"); }
    public BedrockCodecs.Color skyRgb() { return component("minecraft:sky_color").get("sky_color", BedrockCodecs.COLOR_255, null); }
    public BedrockCodecs.Color waterRgb() { return component("minecraft:water_appearance").get("surface_color", BedrockCodecs.COLOR_255, null); }
    public String skyColor() { return component("minecraft:sky_color").text("sky_color"); }
    public String waterColor() { return component("minecraft:water_appearance").text("surface_color"); }
    public Float waterOpacity() { return component("minecraft:water_appearance").get("surface_opacity", FLOAT.range(0F, 1F), null); }

    public record Addition(String asset, float chance) {}
    public record Ambience(String loop, String mood, Addition addition) {}
    public record Music(String definition, Float volumeMultiplier, boolean underwaterMusic) {}
    public record Vegetation(BedrockCodecs.Color color, String colorMap, boolean shaded) {}
    public record Precipitation(float ash, float whiteAsh, float redSpores, float blueSpores) {}

    private static final JsonDecoder<Addition> ADDITION = in -> new Addition(in.get("asset", STRING.nonEmpty()),
            in.get("chance", FLOAT.range(0F, 1F)));

    public Ambience ambience(boolean underwater) {
        return ambience(component("minecraft:ambient_sounds"), underwater);
    }

    private Ambience ambience(JsonInput sounds, boolean underwater) {
        boolean separate = supports(V1_21_120);
        String prefix = underwater && separate ? "underwater_" : "";
        Addition addition;
        if (separate) {
            addition = sounds.get(prefix + "addition", ADDITION, null);
        } else {
            String asset = sounds.get("addition", STRING, "");
            addition = asset.isEmpty() ? null : new Addition(asset, 0.0111F);
        }
        return new Ambience(sounds.get(prefix + "loop", STRING, null), sounds.get(prefix + "mood", STRING, null), addition);
    }

    public Music music() {
        var music = component("minecraft:biome_music");
        return new Music(supports(V1_21_70) ? music.text("music_definition") : null,
                music.get("volume_multiplier", FLOAT.range(0F, 1F), null),
                supports(V1_21_110) && music.get("underwater_music", BOOLEAN, false));
    }

    public Vegetation grass() { return vegetation("minecraft:grass_appearance"); }
    public Vegetation foliage() { return vegetation("minecraft:foliage_appearance"); }
    public Vegetation dryFoliage() {
        return supports(V1_21_70) ? vegetation("minecraft:dry_foliage_color") : new Vegetation(null, null, false);
    }

    private Vegetation vegetation(String name) {
        var value = component(name);
        boolean shaded = name.equals("minecraft:grass_appearance") && supports(V1_21_100)
                && value.get("grass_is_shaded", BOOLEAN, false);
        if (value.raw("color") instanceof JsonObject)
            return new Vegetation(null, value.field("color").get("color_map", STRING), shaded);
        return new Vegetation(value.get("color", BedrockCodecs.COLOR_255, null), null, shaded);
    }

    public Precipitation precipitation() {
        if (!supports(V1_21_110)) return new Precipitation(0F, 0F, 0F, 0F);
        var value = component("minecraft:precipitation");
        if (value.object().keySet().stream().filter(key -> switch (key) {
            case "ash", "white_ash", "red_spores", "blue_spores" -> true;
            default -> false;
        }).count() > 1) throw value.expected("at most one precipitation type");
        return new Precipitation(value.get("ash", FLOAT, 0F), value.get("white_ash", FLOAT, 0F),
                value.get("red_spores", FLOAT, 0F), value.get("blue_spores", FLOAT, 0F));
    }

    private String reference(String name) {
        return supports(V1_21_70) ? component("minecraft:" + name).text(name) : null;
    }
    public String atmosphereIdentifier() { return reference("atmosphere_identifier"); }
    public String lightingIdentifier() { return reference("lighting_identifier"); }
    public String waterIdentifier() { return reference("water_identifier"); }
    public String colorGradingIdentifier() { return reference("color_grading_identifier"); }
    public String cubemapIdentifier() { return supports(V1_21_130) ? reference("cubemap_identifier") : null; }

    public record Legacy(JsonObject source) {
        public String fogIdentifier() { return JsonInput.root(source).text("fog_identifier"); }
        public String fogColor() { return JsonInput.root(source).text("fog_color"); }
        public String waterFogColor() { return JsonInput.root(source).text("water_fog_color"); }
        public Float waterFogDistance() { return JsonInput.root(source).get("water_fog_distance", NUMBER, null); }
        public String waterColor() { return JsonInput.root(source).text("water_surface_color"); }
        public Float waterTransparency() { return JsonInput.root(source).get("water_surface_transparency", NUMBER, null); }
        public boolean inheritFog() { return JsonInput.root(source).flag("inherit_from_prior_fog"); }
        public boolean removePriorFog() { return JsonInput.root(source).flag("remove_all_prior_fog"); }
    }

    public static Map<String, Legacy> legacy(JsonObject document) {
        JsonDecoder<Legacy> biome = in -> new Legacy(in.object());
        return JsonInput.root(document).get("biomes", biome.members());
    }
}
