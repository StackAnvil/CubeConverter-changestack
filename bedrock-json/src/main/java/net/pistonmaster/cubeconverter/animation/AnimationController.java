package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record AnimationController(String initial, Map<String, State> states) implements ControllerPlayback.Definition {
    public record Transition(String target, Expression condition) implements ControllerPlayback.Transition {}
    public record Reference(String name, Expression weight) implements ControllerPlayback.Reference {}
    public record Point(float input, float output) {}
    public record Variable(Expression input, List<Point> curve) implements ControllerPlayback.Variable {
        public float remap(float value) {
            return interpolate(curve, value);
        }
    }

    private static float interpolate(List<Point> curve, float value) {
        if (curve.isEmpty()) return value;
        Point left = curve.get(0);
        if (value <= left.input) return left.output;
        for (int i = 1; i < curve.size(); i++) {
            Point right = curve.get(i);
            if (value <= right.input) {
                // Computing the distance from the upper key matters for exact Molang comparisons.
                float remaining = (right.input - value) / (right.input - left.input);
                return remaining * left.output + (1 - remaining) * right.output;
            }
            left = right;
        }
        return left.output;
    }

    /** Seconds since leaving the state and the fraction of its pose still visible at each key. */
    public record Blend(float seconds, List<Point> curve) {
        static final Blend NONE = new Blend(0);

        public Blend {
            curve = List.copyOf(curve);
        }

        public Blend(float seconds) {
            this(seconds, List.of());
        }

        public float outgoingWeight(float elapsed) {
            if (curve.isEmpty()) return elapsed >= seconds ? 0 : 1 - elapsed / seconds;
            // Blend curves start at full weight unless a key at zero overrides it.
            Point first = curve.get(0);
            if (elapsed < first.input) return 1 + (first.output - 1) * (elapsed / first.input);
            return interpolate(curve, elapsed);
        }
    }

    public record State(List<Reference> animations, List<Transition> transitions, Map<String, Variable> variables,
                        List<String> entry, List<String> exit, Blend transition, boolean shortestPath,
                        AnimationEvents events) implements ControllerPlayback.State {
        public State(List<Reference> animations, List<Transition> transitions, Map<String, Variable> variables,
                     List<String> entry, List<String> exit, float blend, boolean shortestPath, AnimationEvents events) {
            this(animations, transitions, variables, entry, exit, new Blend(blend), shortestPath, events);
        }

        @Override public float blend() { return transition.seconds(); }
        @Override public float outgoingWeight(float elapsed) { return transition.outgoingWeight(elapsed); }

        /** States constructed through the 2.0 API have no authored effects. */
        public State(List<Reference> animations, List<Transition> transitions, Map<String, Variable> variables,
                     List<String> entry, List<String> exit, float blend, boolean shortestPath) {
            this(animations, transitions, variables, entry, exit, blend, shortestPath,
                    new AnimationEvents(List.of(), List.of(), List.of()));
        }
    }

    /** State and per-state reference limits. Each event category has its own budget. */
    public record Limits(int states, int references, int events, float seconds) {
        public Limits {
            if (states < 1 || references < 0 || events < 0 || !(seconds >= 0))
                throw new IllegalArgumentException("Invalid controller limits");
        }
    }

    private static final JsonDecoder<List<String>> SCRIPTS = JsonCodecs.STRING.singleOrList();
    private static final JsonDecoder<Expression> WEIGHT = JsonCodecs.BOOLEAN
            .<Expression>map(flag -> new Expression.Constant(flag ? 1 : 0))
            .when(value -> value instanceof JsonPrimitive p && p.isBoolean(), ExpressionReader.CODEC);
    private static final JsonDecoder<Float> REMAP_KEY = BedrockCodecs.FLOAT_KEY.normalized(key -> key == 0 ? 0F : key);
    private static final JsonDecoder<List<Point>> REMAP_CURVE = in -> {
        // Bedrock walks the JSON member names in text order before converting them to numbers.
        var points = new LinkedHashMap<Float, Point>();
        for (String name : in.object().keySet().stream().sorted().toList()) {
            float input = in.key(name, REMAP_KEY);
            if (points.containsKey(input)) throw in.field(name).expected("unique key");
            points.put(input, new Point(input, in.get(name, JsonCodecs.NUMBER)));
        }
        if (points.isEmpty()) throw in.expected("nonempty remap curve");
        return List.copyOf(points.values());
    };
    private static final JsonDecoder<Variable> VARIABLE = in -> new Variable(
            in.get("input", ExpressionReader.CODEC),
            in.get("remap_curve", REMAP_CURVE, List.of()));

    public static AnimationController read(JsonObject source, int maxStates, int maxReferences) {
        return decoder(maxStates, maxReferences).decode(source);
    }

    public static JsonDecoder<AnimationController> decoder(int maxStates, int maxReferences) {
        return decoder(new Limits(maxStates, maxReferences, Integer.MAX_VALUE, Float.POSITIVE_INFINITY));
    }

    public static JsonDecoder<AnimationController> decoder(Limits limits) {
        var time = BedrockCodecs.TIME.normalized(key -> key == 0 ? 0F : key)
                .validate(seconds -> seconds <= limits.seconds, "duration within host limit");
        var curve = JsonCodecs.FLOAT.range(0F, 1F).sortedKeys(time, JsonDecoder.Duplicate.REJECT)
                .validate(points -> !points.isEmpty(), "nonempty blend curve")
                .map(points -> {
                    var keys = points.entrySet().stream().map(e -> new Point(e.getKey(), e.getValue())).toList();
                    return new Blend(keys.get(keys.size() - 1).input(), keys);
                });
        var blend = curve.when(JsonObject.class::isInstance, JsonCodecs.FLOAT.nonNegative()
                .validate(seconds -> seconds <= limits.seconds, "duration within host limit")
                .map(Blend::new));
        var events = AnimationEvents.decoder(true, limits.events, limits.seconds);
        var references = JsonDecoder.<Reference>flattenedList(0, limits.references, remaining ->
                WEIGHT.singleOrMap(key -> new Expression.Constant(1), remaining)
                        .map(group -> group.entrySet().stream().map(e -> new Reference(e.getKey(), e.getValue())).toList()))
                .validate(entries -> !entries.isEmpty(), "nonempty animation list");
        var variables = VARIABLE.nonEmptyMap(Integer.MAX_VALUE);
        return in -> {
            var definitions = in.field("states").object();
            // Transitions take the first matching state in lexical order. The initial state is exact.
            var targets = new LinkedHashMap<String, String>();
            for (String name : definitions.keySet())
                targets.merge(BedrockNames.lowercase(name), name, (a, b) -> a.compareTo(b) < 0 ? a : b);
            JsonDecoder<Transition> transition = ExpressionReader.CODEC.singletonEntry((name, expression) ->
                    new Transition(targets.get(BedrockNames.lowercase(name)), expression))
                    .validate(t -> t.target() != null, "known transition target");
            JsonDecoder<State> stateDecoder = state -> {
                var fade = state.get("blend_transition", blend, Blend.NONE);
                return new State(state.get("animations", references, List.of()),
                        state.list("transitions", transition), state.get("variables", variables, Map.of()),
                        state.get("on_entry", SCRIPTS, List.of()), state.get("on_exit", SCRIPTS, List.of()),
                        fade, state.flag("blend_via_shortest_path"), events.decode(state));
            };
            var states = in.get("states", stateDecoder.nonEmptyMap(limits.states));
            String initial = in.get("initial_state", JsonCodecs.TEXT, "default");
            return new AnimationController(states.containsKey(initial) ? initial : Collections.min(states.keySet()), states);
        };
    }
}
