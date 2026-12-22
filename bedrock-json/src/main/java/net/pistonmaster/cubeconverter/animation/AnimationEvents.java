package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public record AnimationEvents(List<Script> scripts, List<Sound> sounds, List<Particle> particles) {
    public interface Timed { float time(); }
    public record Script(float time, String source) implements Timed {}
    public record Sound(float time, String effect, String locator) implements Timed {}
    public record Particle(float time, String effect, String locator, boolean attached, Expression initialization)
            implements Timed {}

    public static AnimationEvents read(JsonObject source, boolean controller, int limit, float maxTime) {
        var input = JsonInput.root(source);
        return new AnimationEvents(controller ? List.of() : entries(input.field("timeline"), false, limit, maxTime,
                time -> value -> new Script(time, JsonCodecs.STRING.decode(value))),
                entries(input.field("sound_effects"), controller, limit, maxTime, time -> item ->
                        new Sound(time, name(item.raw("effect")), name(item.raw("locator")))),
                entries(input.field("particle_effects"), controller, limit, maxTime, time -> item ->
                        new Particle(time, name(item.raw("effect")), name(item.raw("locator")),
                                !item.has("bind_to_actor") || item.flag("bind_to_actor"),
                                item.get("pre_effect_script", ExpressionReader.CODEC, new Expression.Constant(0)))));
    }

    private static String name(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return "";
        String name = value.getAsString();
        if (name.length() > 512 || name.indexOf(0) >= 0) throw new IllegalArgumentException("Invalid event name");
        return name;
    }

    private interface AtTime<T> { JsonDecoder<T> at(float time); }

    private static <T extends Timed> List<T> entries(JsonInput source, boolean controller, int limit,
                                                      float maxTime, AtTime<T> decoder) {
        if (source.value() == null) return List.of();
        if (controller) {
            if (source.array().size() > limit) throw source.expected("fewer controller effects");
            return decoder.at(0).list().decode(source);
        }
        if (source.object().size() > limit) throw source.expected("fewer event times");
        var result = new ArrayList<T>();
        for (String key : source.object().keySet()) {
            float time = Float.parseFloat(key);
            var value = source.field(key);
            if (!Float.isFinite(time) || time < 0 || time > maxTime) throw value.expected("valid event time");
            int count = value.value().isJsonArray() ? value.array().size() : 1;
            if (count > limit - result.size()) throw value.expected("fewer events");
            result.addAll(decoder.at(time).singleOrList().decode(value));
        }
        result.sort(Comparator.comparingDouble(Timed::time));
        return List.copyOf(result);
    }

    public float end() {
        float end = 0;
        for (List<? extends Timed> list : List.of(scripts, sounds, particles))
            if (!list.isEmpty()) end = Math.max(end, list.get(list.size() - 1).time());
        return end;
    }
}
