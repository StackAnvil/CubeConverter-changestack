package net.pistonmaster.cubeconverter.data.bedrock;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.Molang;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Authored bindings and optional flags. The client decides how to evaluate conditions and defaults. */
public record BedrockEntityOptions(Map<String, String> itemBindings, Map<String, String> soundEffects,
                                   Map<String, String> particleEffects, Map<String, String> particleEmitters,
                                   Boolean enableAttachables, Boolean hideArmor, Boolean heldItemIgnoresLighting,
                                   String queryableGeometry, JsonElement minEngineVersion, SpawnEgg spawnEgg,
                                   Expression heldItemScaleExpression) {
    private static final Expression.Constant DEFAULT_SCALE = new Expression.Constant(1F);

    public BedrockEntityOptions(Map<String, String> itemBindings, Map<String, String> soundEffects,
                                Map<String, String> particleEffects, Map<String, String> particleEmitters,
                                Boolean enableAttachables, Boolean hideArmor, Boolean heldItemIgnoresLighting,
                                String queryableGeometry, JsonElement minEngineVersion, SpawnEgg spawnEgg, float heldItemScale) {
        this(itemBindings, soundEffects, particleEffects, particleEmitters, enableAttachables, hideArmor,
                heldItemIgnoresLighting, queryableGeometry, minEngineVersion, spawnEgg, new Expression.Constant(positiveScale(heldItemScale)));
    }

    public BedrockEntityOptions {
        if (heldItemScaleExpression == null || heldItemScaleExpression instanceof Expression.Constant c && c.value() <= 0)
            heldItemScaleExpression = DEFAULT_SCALE;
        itemBindings = Collections.unmodifiableMap(new LinkedHashMap<>(itemBindings));
        soundEffects = Map.copyOf(soundEffects);
        particleEffects = Map.copyOf(particleEffects);
        particleEmitters = Map.copyOf(particleEmitters);
        minEngineVersion = minEngineVersion == null ? null : minEngineVersion.deepCopy();
    }

    /** Hosts without a Molang context get the constant size or the default. */
    public float heldItemScale() {
        return heldItemScaleExpression instanceof Expression.Constant c ? c.value() : 1F;
    }

    /** Evaluate with the holder's current variables. This scale applies only to the main hand. */
    public <E extends Exception> float heldItemScale(Molang.Numbers<E> engine) throws E {
        return positiveScale(engine.value(heldItemScaleExpression));
    }

    private static float positiveScale(float value) {
        return value > 0 && Float.isFinite(value) ? value : 1F;
    }

    @Override
    public JsonElement minEngineVersion() {
        return minEngineVersion == null ? null : minEngineVersion.deepCopy();
    }

    public record SpawnEgg(String baseColor, String overlayColor, String texture, Integer textureIndex) {}

    static final JsonDecoder<String> VALUE = JsonCodecs.TEXT.when(JsonElement::isJsonPrimitive, in -> null);
    static final JsonDecoder<Map<String, String>> ENTRIES = JsonCodecs.TEXT
            .membersWhere(JsonElement::isJsonPrimitive).when(JsonElement::isJsonObject, in -> Map.of());

    private static final JsonDecoder<Boolean> FLAG = in -> in.value().isJsonPrimitive() ? in.value().getAsBoolean() : null;
    private static final JsonDecoder<Map<String, String>> ITEM =
            JsonCodecs.TEXT.map(name -> Map.of(name, "")).when(JsonElement::isJsonPrimitive, ENTRIES);
    private static final JsonDecoder<SpawnEgg> EGG = JsonDecoder.recordOf(
            VALUE.optional("base_color"), VALUE.optional("overlay_color"), VALUE.optional("texture"),
            JsonDecoder.of(in -> in.value().getAsInt()).optional("texture_index"), SpawnEgg::new)
            .when(JsonElement::isJsonObject, in -> null);
    private static final JsonDecoder<Expression> SCALE = in -> {
        if (in.value() instanceof JsonPrimitive p) {
            if (p.isNumber()) return new Expression.Constant(positiveScale(p.getAsFloat()));
            if (p.isString() && !p.getAsString().isBlank()) return new Expression.Script(p.getAsString());
        }
        return DEFAULT_SCALE;
    };

    public static final JsonDecoder<BedrockEntityOptions> DECODER = JsonDecoder.object(in -> new BedrockEntityOptions(
            in.get("item", ITEM, Map.of()), in.get("sound_effects", ENTRIES, Map.of()),
            in.get("particle_effects", ENTRIES, Map.of()), in.get("particle_emitters", ENTRIES, Map.of()),
            in.get("enable_attachables", FLAG, null), in.get("hide_armor", FLAG, null),
            in.get("held_item_ignores_lighting", FLAG, null), in.get("queryable_geometry", VALUE, null),
            in.raw("min_engine_version"), in.get("spawn_egg", EGG, null), in.get("held_item_scale", SCALE, DEFAULT_SCALE)));

    public static final BedrockEntityOptions EMPTY = parse(new JsonObject());

    public static BedrockEntityOptions parse(JsonObject description) {
        return DECODER.decode(description);
    }
}
