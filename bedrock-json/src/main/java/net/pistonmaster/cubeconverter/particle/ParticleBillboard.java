package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionCodec;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** A declared flipbook masks ordinary UVs. Typed effects validate all declared fields first. */
public record ParticleBillboard(List<Expression> size, String facing, Direction direction, List<Expression> uv,
                                List<Expression> uvSize, int width, int height, Flipbook flipbook, List<String> diagnostics) {
    // Billboard numeric literals can overflow a float. Animation constants require finite values.
    public record Operand(float number, String script, Integer version) {
        public Operand(float number, String script) { this(number, script, null); }
    }
    public record Direction(boolean custom, List<Operand> vector, float thresholdSquared, boolean readUv,
                            List<String> diagnostics) {}
    public record Flipbook(List<Operand> base, List<Float> size, List<Float> step, Operand maxFrame,
                           float framesPerSecond, boolean stretch, boolean loop) {}

    private static final Operand ZERO = new Operand(0, null);
    private static final List<Operand> ZERO_VECTOR = List.of(ZERO, ZERO, ZERO);
    private static final float DEFAULT_THRESHOLD = .01F;

    public static final JsonDecoder<Direction> DIRECTION = in -> direction(in, false);

    private static Direction direction(JsonInput in, boolean legacy) {
        if (in.value() == null) return defaults(true, List.of());
        if (in.value().isJsonNull()) return new Direction(false, ZERO_VECTOR, 0, true, List.of());
        if (!(in.value() instanceof JsonObject))
            return defaults(false, List.of("Invalid particle direction section. Retained defaults and skipped UV settings."));
        String mode = in.raw("mode") instanceof JsonPrimitive p && p.isString() ? p.getAsString() : "derive_from_velocity";
        if (mode.equals("derive_from_velocity")) {
            var issues = new ArrayList<String>();
            float speed = number(in.field("min_speed_threshold"), 0, issues, "Particle speed threshold must be a number. Used zero.");
            return new Direction(false, ZERO_VECTOR, speed * speed, true, List.copyOf(issues));
        }
        if (!mode.equals("custom"))
            return defaults(true, List.of("Unknown particle direction mode. Retained the default direction."));
        if (!in.has("custom_direction"))
            return defaults(false, List.of("Custom particle direction is missing. Retained defaults and skipped UV settings."));
        var vector = in.field("custom_direction");
        if (!(vector.value() instanceof JsonArray values) || values.size() != 3)
            return new Direction(true, ZERO_VECTOR, DEFAULT_THRESHOLD, true,
                    List.of("Custom particle direction must have three components. Used the zero vector."));
        var issues = new ArrayList<String>();
        var axes = new ArrayList<Operand>();
        for (int i = 0; i < 3; i++) axes.add(operand(vector.index(i), 0, legacy, issues,
                "Custom particle direction component " + i + " must be a number or Molang expression. Used zero."));
        return new Direction(true, List.copyOf(axes), DEFAULT_THRESHOLD, true, List.copyOf(issues));
    }

    private static Direction defaults(boolean readUv, List<String> issues) {
        return new Direction(false, ZERO_VECTOR, DEFAULT_THRESHOLD, readUv, issues);
    }

    private static final FormatVersion TYPED = new FormatVersion(1, 20, 80);

    static ParticleBillboard forEffect(JsonInput input, String version) {
        if (input.value() == null) return DECODER.decode(input.withValue(new JsonObject()));
        if (version == null) return DECODER.decode(input);
        return FormatVersion.parse(version).compareTo(TYPED) < 0 ? read(input, true) : typed(input);
    }

    public static final JsonDecoder<ParticleBillboard> DECODER = JsonDecoder.object(in -> read(in, false));

    private static ParticleBillboard read(JsonInput in, boolean legacy) {
        var direction = direction(in.field("direction"), legacy);
        var issues = new ArrayList<String>();
        var uv = direction.readUv ? in.objectOrEmpty("uv") : in.withValue(new JsonObject());
        if (!(uv.value() instanceof JsonObject)) {
            issues.add("Invalid particle UV section. Used the full texture.");
            uv = uv.withValue(new JsonObject());
        }
        if (uv.has("texturewidth")) issues.add("Ignored texturewidth. Use texture_width.");
        if (uv.has("textureheight")) issues.add("Ignored textureheight. Use texture_height.");
        int width = dimension(uv.field("texture_width"), issues);
        int height = dimension(uv.field("texture_height"), issues);
        boolean declared = uv.has("flipbook");
        var animation = uv.field("flipbook");
        Flipbook flipbook = null;
        if (declared && (animation.value().isJsonObject() || animation.value().isJsonNull())) {
            if (animation.value().isJsonNull()) animation = animation.withValue(new JsonObject());
            flipbook = flipbook(animation, legacy, issues);
        }
        var facing = in.raw("facing_camera_mode") instanceof JsonPrimitive p && p.isString() ? p.getAsString() : null;
        return new ParticleBillboard(vector(in, "size", 1, legacy, issues), facing, direction,
                declared ? null : vector(uv, "uv", 0, legacy, issues),
                declared ? null : vector(uv, "uv_size", 1, legacy, issues),
                width, height, flipbook, List.copyOf(issues));
    }

    private static List<Expression> vector(JsonInput in, String name, float fallback, boolean legacy, List<String> issues) {
        if (!in.has(name)) return null;
        var field = in.field(name);
        if (!(field.value() instanceof JsonArray values) || values.size() != 2) {
            issues.add("Particle " + name + " must have two components. Used its default.");
            return null;
        }
        if (!legacy) return ExpressionCodec.VEC2.decode(field);
        var pair = new ArrayList<Expression>(2);
        for (int i = 0; i < 2; i++) {
            var part = field.index(i);
            if (part.value().isJsonPrimitive()) pair.add(ExpressionCodec.SCALAR.decode(part));
            else {
                issues.add("Particle " + name + " component " + i + " is invalid. Used its default.");
                pair.add(new Expression.Constant(fallback));
            }
        }
        return List.copyOf(pair);
    }

    private static final JsonDecoder<Expression> EXPRESSION = in -> {
        if (in.required() instanceof JsonPrimitive p && p.isBoolean()) throw in.expected("number or MoLang expression");
        return ExpressionCodec.SCALAR.decode(in);
    };
    private static final JsonDecoder<List<Expression>> VECTOR = EXPRESSION.listOfSize(2);
    private static final JsonDecoder<Operand> OPERAND = EXPRESSION.map(expression -> {
        if (expression instanceof Expression.Constant c) return new Operand(c.value(), null);
        var script = (Expression.Script) expression;
        return new Operand(0, script.source(), script.version());
    });
    private static final JsonDecoder<List<Operand>> DIRECTION_VECTOR = OPERAND.listOfSize(3);
    private static final JsonDecoder<List<Operand>> BASE = OPERAND.listOfSize(2);
    private static final JsonDecoder<List<Float>> PAIR = JsonCodecs.FLOAT.listOfSize(2);

    private static void fields(JsonInput input, Set<String> allowed) {
        for (String key : input.object().keySet()) {
            if (!allowed.contains(key)) throw new CodecException(input.field(key).path(), "Unknown billboard field");
        }
    }

    private static ParticleBillboard typed(JsonInput in) {
        fields(in, Set.of("size", "facing_camera_mode", "direction", "uv"));
        var size = in.get("size", VECTOR);
        var facing = in.get("facing_camera_mode", JsonCodecs.STRING, null);
        var direction = in.get("direction", ParticleBillboard::typedDirection, defaults(true, List.of()));
        var uv = in.objectOrEmpty("uv");
        fields(uv, Set.of("texture_width", "texture_height", "uv", "uv_size", "flipbook"));
        int width = uv.get("texture_width", JsonCodecs.INT, 1);
        int height = uv.get("texture_height", JsonCodecs.INT, 1);
        var origin = uv.get("uv", VECTOR, null);
        var extent = uv.get("uv_size", VECTOR, null);
        var flipbook = uv.get("flipbook", ParticleBillboard::typedFlipbook, null);
        return new ParticleBillboard(size, facing, direction, flipbook == null ? origin : null,
                flipbook == null ? extent : null, width, height, flipbook, List.of());
    }

    private static Direction typedDirection(JsonInput in) {
        fields(in, Set.of("mode", "custom_direction", "min_speed_threshold"));
        boolean custom = switch (BedrockNames.lowercase(in.get("mode", JsonCodecs.STRING))) {
            case "custom" -> true;
            case "derive_from_velocity" -> false;
            default -> throw in.field("mode").expected("custom or derive_from_velocity");
        };
        var vector = in.get("custom_direction", DIRECTION_VECTOR, ZERO_VECTOR);
        float speed = in.get("min_speed_threshold", JsonCodecs.FLOAT, .1F);
        return new Direction(custom, vector, speed * speed, true, List.of());
    }

    private static Flipbook typedFlipbook(JsonInput in) {
        fields(in, Set.of("base_UV", "size_UV", "step_UV", "max_frame", "frames_per_second",
                "stretch_to_lifetime", "loop"));
        return new Flipbook(in.get("base_UV", BASE), in.get("size_UV", PAIR, List.of(1F, 1F)),
                in.get("step_UV", PAIR, List.of(0F, 0F)), in.get("max_frame", OPERAND),
                in.get("frames_per_second", JsonCodecs.FLOAT, 0F),
                in.get("stretch_to_lifetime", JsonCodecs.BOOLEAN, false), in.get("loop", JsonCodecs.BOOLEAN, false));
    }

    private static Flipbook flipbook(JsonInput in, boolean legacy, List<String> issues) {
        var base = in.field("base_UV");
        List<Operand> origin;
        if (base.value() instanceof JsonArray array && array.size() == 2) {
            String message = "Particle flipbook base component must be a number or Molang expression. Used zero.";
            origin = List.of(operand(base.index(0), 0, legacy, issues, message),
                    operand(base.index(1), 0, legacy, issues, message));
        } else {
            issues.add(missing(base) ? "Particle flipbook base UV is missing. Used zero."
                    : "Particle flipbook base UV must have two components. Used zero.");
            origin = List.of(ZERO, ZERO);
        }
        return new Flipbook(origin, pair(in.field("size_UV"), 1, issues), pair(in.field("step_UV"), 0, issues),
                operand(in.field("max_frame"), 1, legacy, issues, "Particle flipbook frame count is missing. Used one."),
                number(in.field("frames_per_second"), 0, issues, INVALID_NUMBER),
                flag(in.field("stretch_to_lifetime"), issues), flag(in.field("loop"), issues));
    }

    private static boolean missing(JsonInput in) { return in.value() == null || in.value().isJsonNull(); }

    private static int dimension(JsonInput in, List<String> issues) {
        if (missing(in)) return 1;
        if (in.value() instanceof JsonPrimitive value) {
            if (value.isBoolean()) return 1;
            if (value.isNumber() && value.getAsString().matches("-?[0-9]+")) return Math.max(1, value.getAsBigInteger().intValue());
        }
        issues.add("Particle texture dimension must be an integer. Used one.");
        return 1;
    }

    private static Operand operand(JsonInput in, float fallback, boolean legacy, List<String> issues, String message) {
        if (in.value() instanceof JsonPrimitive p && p.isString() || !legacy && in.value() instanceof JsonObject) {
            try {
                var script = (Expression.Script) ExpressionCodec.SCALAR.decode(in);
                return new Operand(0, script.source(), script.version());
            } catch (CodecException invalid) {
                issues.add(message);
                return new Operand(fallback, null);
            }
        }
        if (missing(in)) issues.add(message);
        return new Operand(number(in, fallback, issues, message), null);
    }

    private static final String INVALID_NUMBER = "Particle flipbook numeric field has an invalid type. Retained its default.";

    private static List<Float> pair(JsonInput in, float fallback, List<String> issues) {
        if (in.value() instanceof JsonArray array && array.size() == 2)
            return List.of(number(in.index(0), fallback, issues, INVALID_NUMBER), number(in.index(1), fallback, issues, INVALID_NUMBER));
        if (!missing(in)) issues.add("Particle flipbook size and step must have two numeric components. Retained their defaults.");
        return List.of(fallback, fallback);
    }

    private static float number(JsonInput in, float fallback, List<String> issues, String message) {
        if (missing(in)) return fallback;
        if (in.value() instanceof JsonPrimitive p) {
            if (p.isNumber()) return p.getAsFloat();
            if (p.isBoolean()) return p.getAsBoolean() ? 1 : 0;
        }
        issues.add(message);
        return fallback;
    }

    private static boolean flag(JsonInput in, List<String> issues) {
        if (missing(in)) return false;
        if (in.value() instanceof JsonPrimitive p && p.isBoolean()) return p.getAsBoolean();
        issues.add("Particle flipbook flag must be a Boolean. Used false.");
        return false;
    }
}
