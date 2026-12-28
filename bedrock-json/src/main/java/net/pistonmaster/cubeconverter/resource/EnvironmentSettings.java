package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Collections;
import java.util.List;
import java.util.NavigableMap;
import java.util.TreeMap;
import java.util.function.BiFunction;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Biome visual settings. Keep authored time keys and leave interpolation to the renderer. */
public final class EnvironmentSettings {
    private static final FormatVersion CAUSTICS = new FormatVersion(1, 21, 80);
    private static final FormatVersion TEMPERATURE = new FormatVersion(1, 21, 90);
    private static final FormatVersion REMOVE_SAMPLE_WIDTH = new FormatVersion(1, 21, 120);
    private static final FormatVersion BIOME_WATER_COLOR = new FormatVersion(1, 26, 0);

    private EnvironmentSettings() {}

    public record Curve<T>(T constant, NavigableMap<Float, T> keys) {}
    public record Horizon(Curve<Float> min, Curve<Float> start, Curve<Float> mieStart, Curve<Float> max) {}
    public record Atmosphere(Horizon horizon, Curve<Float> rayleigh, Curve<Float> sunMie, Curve<Float> moonMie,
                             Curve<Float> sunGlare, Curve<Integer> zenithColor, Curve<Integer> horizonColor) {}
    public record Light(Curve<Integer> color, Curve<Float> illuminance) {}
    public record Lighting(Light ambient, Light sun, Light moon, Light flash, Float orbitalOffsetDegrees,
                           Curve<Float> skyIntensity, Curve<Float> emissiveDesaturation) {}

    public record Caustics(Boolean enabled, Float frameLength, Float scale, Float power, String texture) {
        public Caustics(Boolean enabled, Float frameLength, Float scale, Float power) {
            this(enabled, frameLength, scale, power, null);
        }
    }

    public record Waves(Boolean enabled, Float frequency, Integer octaves, Float depth, Float speed, Float shape,
                        Float pull, Float mix, Float frequencyScaling, Float speedScaling, Float directionIncrement,
                        Float sampleWidth) {
        public Waves(Boolean enabled, Float frequency, Integer octaves, Float depth, Float speed, Float shape,
                     Float pull, Float mix, Float frequencyScaling, Float speedScaling) {
            this(enabled, frequency, octaves, depth, speed, shape, pull, mix, frequencyScaling, speedScaling, null, null);
        }
    }

    public record Water(Float chlorophyll, Float suspendedSediment, Float cdom, Caustics caustics, Waves waves,
                        Float biomeWaterColorContribution) {
        public Water(Float chlorophyll, Float suspendedSediment, Float cdom, Caustics caustics, Waves waves) {
            this(chlorophyll, suspendedSediment, cdom, caustics, waves, null);
        }
    }

    /** The luminance threshold is shadowsMax for shadows, highlightsMin for highlights and absent for midtones. */
    public record Grade(List<Float> contrast, List<Float> gain, List<Float> gamma, List<Float> offset, List<Float> saturation,
                        Boolean enabled, Float luminanceThreshold) {
        public Grade(List<Float> contrast, List<Float> gain, List<Float> gamma, List<Float> offset, List<Float> saturation) {
            this(contrast, gain, gamma, offset, saturation, null, null);
        }
    }

    public record Temperature(Boolean enabled, String type, Float temperature) {}
    public record ColorGrading(Grade shadows, Grade midtones, Grade highlights, Temperature temperature,
                               String toneMapping) {}

    private static <T> JsonDecoder<Curve<T>> curve(JsonDecoder<T> value) {
        return in -> {
            if (!(in.value() instanceof JsonObject object))
                return new Curve<>(value.decode(in), Collections.emptyNavigableMap());
            var keys = new TreeMap<Float, T>();
            for (String key : object.keySet()) {
                float time;
                try {
                    time = Float.parseFloat(key);
                } catch (NumberFormatException invalid) {
                    throw in.field(key).expected("numeric time");
                }
                if (!Float.isFinite(time)) throw in.field(key).expected("finite time");
                keys.put(time, value.decode(in.field(key)));
            }
            return new Curve<>(null, Collections.unmodifiableNavigableMap(keys));
        };
    }

    private static final JsonDecoder<Curve<Float>> NUMBER_CURVE = curve(FLOAT);
    private static final JsonDecoder<Curve<Integer>> COLOR_CURVE = curve(BedrockCodecs.COLOR_255.map(BedrockCodecs.Color::rgb));
    private static final JsonDecoder<Light> LIGHT = in ->
            new Light(in.get("color", COLOR_CURVE, null), in.get("illuminance", NUMBER_CURVE, null));
    private static final JsonDecoder<List<Float>> RGB = FLOAT.listOfSize(3);

    private static Grade grade(JsonInput grades, String band) {
        if (!grades.has(band)) return null;
        var in = grades.field(band);
        Float threshold = switch (band) {
            case "shadows" -> in.get("shadowsMax", FLOAT.range(0.1F, 1F), null);
            case "highlights" -> in.get("highlightsMin", FLOAT.range(1F, 4F), null);
            default -> null;
        };
        return new Grade(in.get("contrast", RGB, null), in.get("gain", RGB, null), in.get("gamma", RGB, null),
                in.get("offset", RGB, null), in.get("saturation", RGB, null),
                band.equals("midtones") ? null : in.get("enabled", BOOLEAN, null), threshold);
    }

    private static <T> ResourceIndex.Type<T> settings(String folder, String name, JsonDecoder<T> decoder) {
        String section = "minecraft:" + name + "_settings";
        return ResourceIndex.Type.described(folder + "/", section, decoder.required(section));
    }

    private static <T> ResourceIndex.Type<T> versioned(String name, BiFunction<JsonInput, FormatVersion, T> decoder) {
        String section = "minecraft:" + name + "_settings";
        return ResourceIndex.Type.described(name + "/", section, root -> {
            var version = root.get("format_version", BedrockCodecs.FORMAT_VERSION, root.context().formatVersion());
            return decoder.apply(root.field(section), version);
        });
    }

    // Unversioned inputs from callers use the current schema.
    private static boolean supports(FormatVersion version, FormatVersion since) {
        return version == null || version.compareTo(since) >= 0;
    }

    public static final ResourceIndex.Type<Atmosphere> ATMOSPHERE = settings("atmospherics", "atmosphere", in -> {
        var stops = in.objectOrEmpty("horizon_blend_stops");
        return new Atmosphere(new Horizon(number(stops, "min"), number(stops, "start"), number(stops, "mie_start"),
                number(stops, "max")), number(in, "rayleigh_strength"), number(in, "sun_mie_strength"),
                number(in, "moon_mie_strength"), number(in, "sun_glare_shape"),
                in.get("sky_zenith_color", COLOR_CURVE, null), in.get("sky_horizon_color", COLOR_CURVE, null));
    });

    private static Curve<Float> number(JsonInput in, String key) { return in.get(key, NUMBER_CURVE, null); }

    public static final ResourceIndex.Type<Lighting> LIGHTING = settings("lighting", "lighting", in -> {
        var directional = in.objectOrEmpty("directional_lights");
        var orbital = directional.has("orbital") ? directional.field("orbital") : directional;
        return new Lighting(in.get("ambient", LIGHT, null), orbital.get("sun", LIGHT, null),
                orbital.get("moon", LIGHT, null), directional.get("flash", LIGHT, null),
                orbital.get("orbital_offset_degrees", FLOAT, null), number(in.objectOrEmpty("sky"), "intensity"),
                number(in.objectOrEmpty("emissive"), "desaturation"));
    });

    public static final ResourceIndex.Type<Water> WATER = versioned("water", (in, version) -> {
        var particles = in.objectOrEmpty("particle_concentrations");
        boolean expanded = supports(version, CAUSTICS);
        var c = expanded ? in.objectOrEmpty("caustics") : in.withValue(new JsonObject());
        var w = in.objectOrEmpty("waves");
        var caustics = new Caustics(c.get("enabled", BOOLEAN, null), c.get("frame_length", FLOAT, null),
                c.get("scale", FLOAT, null), c.get("power", FLOAT, null), c.get("texture", STRING, null));
        return new Water(particles.get("chlorophyll", FLOAT, null), particles.get("suspended_sediment", FLOAT, null),
                particles.get("cdom", FLOAT, null), caustics,
                new Waves(w.get("enabled", BOOLEAN, null), w.get("frequency", FLOAT, null), w.get("octaves", INT, null),
                        w.get("depth", FLOAT, null), w.get("speed", FLOAT, null), w.get("shape", FLOAT, null),
                        w.get("pull", FLOAT, null), w.get("mix", FLOAT, null), w.get("frequency_scaling", FLOAT, null),
                        w.get("speed_scaling", FLOAT, null),
                        expanded ? w.get("direction_increment", FLOAT.range(0F, 360F), null) : null,
                        supports(version, REMOVE_SAMPLE_WIDTH) ? null : w.get("sampleWidth", FLOAT.range(0.01F, 1F), null)),
                supports(version, BIOME_WATER_COLOR) ? in.get("biome_water_color_contribution", FLOAT.range(0F, 1F), null) : null);
    });

    public static final ResourceIndex.Type<ColorGrading> COLOR_GRADING = versioned("color_grading", (in, version) -> {
        var grades = in.objectOrEmpty("color_grading");
        var temp = supports(version, TEMPERATURE) ? grades.objectOrEmpty("temperature") : grades.withValue(new JsonObject());
        return new ColorGrading(grade(grades, "shadows"), grade(grades, "midtones"), grade(grades, "highlights"),
                new Temperature(temp.get("enabled", BOOLEAN, null), temp.text("type"), temp.get("temperature", FLOAT, null)),
                in.objectOrEmpty("tone_mapping").text("operator"));
    });
}
