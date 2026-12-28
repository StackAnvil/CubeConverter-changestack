/*
 * This file is part of ViaFabricPlus Bedrock - https://github.com/ViaVersionAddons/viafabricplus-bedrock
 * Copyright (C) 2021-2026 the original authors
 *                         - Florian Reuth <git@florianreuth.de>
 *                         - RK_01/RaphiMC
 * Copyright (C) 2023-2026 ViaVersion and contributors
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

package net.pistonmaster.cubeconverter.particle;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/** Authored actions and triggers. The host decides when to dispatch and how to bind expressions. */
public final class ParticleEvents {
    private ParticleEvents() {}

    public record Spawn(String effect, String type, JsonElement initialization) {}
    public record Leaf(Spawn spawn, String sound, JsonElement expression, String log) {}

    private static final JsonDecoder<String> NAME = JsonCodecs.STRING.nonEmpty();
    private static final JsonDecoder<Spawn> SPAWN = JsonDecoder.recordOf(
            JsonCodecs.TEXT.required("effect"), JsonCodecs.TEXT.required("type"),
            JsonCodecs.JSON.optional("pre_effect_expression"), Spawn::new);
    private static final JsonDecoder<String> SOUND = NAME.required("event_name");
    public static final JsonDecoder<Leaf> LEAF = JsonDecoder.recordOf(
            SPAWN.optional("particle_effect"), SOUND.optional("sound_effect"),
            JsonCodecs.JSON.optional("expression"), JsonCodecs.TEXT.defaulted("log", ""), Leaf::new);

    public record Weighted(float weight, Event event) {}
    public record Event(List<Event> sequence, List<Weighted> randomize, float totalWeight, JsonObject actions) {
        /** Presence matters even when the authored sequence or random choice is empty. */
        public boolean composite() { return actions.has("sequence") || actions.has("randomize"); }

        public Leaf leaf() { return LEAF.decode(actions); }
        public Spawn spawn() { return SPAWN.optional("particle_effect").decode(actions); }
        public String sound() { return SOUND.optional("sound_effect").decode(actions); }
        public JsonElement expression() { return actions.get("expression"); }

        /** Choose from the weighted children using a draw in [0,1). */
        public Event choose(float draw) {
            if (!(draw >= 0 && draw < 1)) throw new IllegalArgumentException("Invalid event draw");
            float remaining = draw * totalWeight;
            for (var option : randomize) {
                if (remaining < option.weight()) return option.event();
                remaining -= option.weight();
            }
            return null;
        }
    }

    public static Map<String, Event> read(JsonObject definitions) {
        return read(definitions, Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public static Map<String, Event> read(JsonObject definitions, int maxDepth, int maxNodes) {
        var reader = new Reader(maxNodes);
        JsonDecoder<Event> event = in -> reader.read(in, maxDepth);
        return event.members().decode(definitions);
    }

    private static final class Reader {
        private int remaining;
        Reader(int remaining) { this.remaining = remaining; }

        Event read(JsonInput value, int depth) {
            if (depth < 0 || remaining-- <= 0) throw new IllegalArgumentException("Particle event budget exceeded");
            JsonDecoder<Event> child = in -> read(in, depth - 1);
            var sequence = value.list("sequence", child);
            JsonDecoder<Float> weight = in -> in.get("weight", BedrockCodecs.WEIGHT, 1F);
            var randomize = value.get("randomize", child.weightedList(weight, Weighted::new), List.of());
            float total = 0;
            for (var option : randomize) total += option.weight();
            if (!Float.isFinite(total)) throw value.expected("finite total weight");
            return new Event(sequence, randomize, total, value.object());
        }
    }

    public record Timed(String key, float seconds, List<String> names) {}
    public record Lifetime(List<String> creation, List<String> expiration, List<Timed> timeline) {}

    private static final JsonDecoder<List<String>> NAMES = NAME.singleOrList();
    private static final JsonDecoder<List<Timed>> TIMELINE = Timeline.ordered(BedrockCodecs.TIME, NAMES, Timed::new);

    private static JsonDecoder<Lifetime> lifetimeDecoder(JsonDecoder<List<Timed>> timeline) {
        return JsonDecoder.recordOf(NAMES.defaulted("creation_event", List.of()),
                NAMES.defaulted("expiration_event", List.of()), timeline.defaulted("timeline", List.of()), Lifetime::new);
    }

    public static final JsonDecoder<Lifetime> LIFETIME = lifetimeDecoder(TIMELINE);

    public record Distance(float distance, List<String> names) {}

    /** One-shot distances use cumulative travel. Repeating distances are independent intervals. */
    public record Emitter(Lifetime lifetime, List<Distance> travel, List<Distance> looping) {
        /** Supply the total distance before and after one emitter update. */
        public void travel(float previous, float current, boolean expired, Consumer<List<String>> sink) {
            if (expired) return;
            for (var event : travel)
                if (previous <= event.distance && event.distance < current) sink.accept(event.names);
            // Even a jump across several complete intervals dispatches each list only once.
            for (var event : looping)
                if (interval(previous / event.distance) != interval(current / event.distance)) sink.accept(event.names);
        }

        private static float interval(float value) {
            // The client truncates to a signed integer, then corrects negative fractions for floor.
            int whole = !Float.isFinite(value) || value >= 0x1p31F || value < -0x1p31F ? Integer.MIN_VALUE : (int) value;
            return (float) (whole - (whole > value ? 1 : 0));
        }
    }

    private static final Pattern PREFIX = Pattern.compile(
            "^\\s*[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");
    private static final Pattern NON_FINITE = Pattern.compile("^\\s*[+-]?(?:inf|nan)", Pattern.CASE_INSENSITIVE);

    // Event maps use the numeric prefix of a JSON key, with zero for a missing prefix.
    private static final JsonDecoder<Float> EVENT_KEY = JsonCodecs.STRING.map(key -> {
        if (NON_FINITE.matcher(key).lookingAt()) throw new IllegalArgumentException("Expected finite event key");
        var prefix = PREFIX.matcher(key);
        return prefix.lookingAt() ? (float) Double.parseDouble(prefix.group()) : 0F;
    }).validate(Float::isFinite, "Expected finite event key");

    private static <T> JsonDecoder<List<T>> emitterMap(JsonDecoder.KeyedEntry<Float, List<String>, T> entry) {
        return in -> {
            // The emitter proxy inserts names in lexical order into a map keyed by float.
            var result = new TreeMap<Float, T>();
            for (var key : new TreeSet<>(in.object().keySet())) {
                float value = in.key(key, EVENT_KEY);
                result.putIfAbsent(value == 0 ? 0F : value, entry.create(key, value, in.get(key, NAMES)));
            }
            return List.copyOf(result.values());
        };
    }

    private static final JsonDecoder<List<Timed>> EMITTER_TIMELINE = emitterMap(Timed::new);
    private static final JsonDecoder<List<Distance>> TRAVEL = emitterMap(
            (key, distance, names) -> new Distance(distance, names));
    private static final JsonDecoder<Distance> INTERVAL = JsonDecoder.recordOf(
            JsonCodecs.FLOAT.required("distance"), NAMES.defaulted("effects", List.of()), Distance::new);

    public static final JsonDecoder<Emitter> EMITTER = JsonDecoder.recordOf(lifetimeDecoder(EMITTER_TIMELINE),
            TRAVEL.defaulted("travel_distance_events", List.of()),
            INTERVAL.list().defaulted("looping_travel_distance_events", List.of()), Emitter::new);

    public static Lifetime lifetime(JsonObject value) { return LIFETIME.decode(value); }

    public static List<String> names(JsonElement value) { return value == null ? List.of() : NAMES.decode(value); }
}
