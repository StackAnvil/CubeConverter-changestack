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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.animation.ExpressionCodec;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.codec.UnionCodec;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/** Bind the four Bedrock particle curve types to the host's MoLang environment. */
public final class ParticleCurves<C> {
    @FunctionalInterface
    public interface Input<C> {
        float evaluate(C context);
    }

    @FunctionalInterface
    public interface Compiler<C> {
        Input<C> compile(String expression, float fallback) throws IOException;

        /** Hosts that select MoLang rules by source version can override this method. */
        default Input<C> compileScript(Expression.Script script, float fallback) throws IOException {
            return compile(script.source(), fallback);
        }
    }

    @FunctionalInterface
    public interface Output<C> {
        void set(C context, float value);
    }

    private record Assignment<C>(Curve<C> curve, Output<C> output) {}
    private final List<Assignment<C>> assignments;

    private ParticleCurves(List<Assignment<C>> assignments) {
        this.assignments = List.copyOf(assignments);
    }

    /** Bind scripts and output slots once. Each render uses the caller's current emitter state. */
    public static <C> ParticleCurves<C> read(JsonElement value, Compiler<C> compiler,
                                             Function<String, Output<C>> output) throws IOException {
        try {
            return DECODER.decode(value).compile(compiler, output);
        } catch (RuntimeException invalid) {
            throw new IOException("Invalid particle curves", invalid);
        }
    }

    /** Validate the entire document before asking the host to compile or allocate variables. */
    public static final class Definitions {
        private final Map<String, Definition> curves;

        private Definitions(Map<String, Definition> curves) {
            this.curves = curves;
        }

        public <C> ParticleCurves<C> compile(Compiler<C> compiler, Function<String, Output<C>> output) throws IOException {
            // Preserve authored script compilation order and assign outputs in variable-name order.
            var compiled = new TreeMap<String, Curve<C>>();
            for (var entry : curves.entrySet()) compiled.put(entry.getKey(), compileCurve(entry.getValue(), compiler));
            var assignments = new ArrayList<Assignment<C>>();
            compiled.forEach((name, curve) -> assignments.add(new Assignment<>(curve, output.apply(name))));
            return new ParticleCurves<>(assignments);
        }
    }

    public void apply(C context) {
        for (var assignment : assignments) {
            Float value = assignment.curve.sample(context);
            if (value != null) assignment.output.set(context, value);
        }
    }

    private record Parameter(Expression.Script expression, float constant) {
        <C> Input<C> bind(Compiler<C> compiler) throws IOException {
            return expression == null ? context -> constant : compiler.compileScript(expression, constant);
        }
    }

    private static JsonDecoder<Parameter> parameter(float fallback, boolean legacy) {
        return in -> {
            var value = in.required();
            if (legacy && !value.isJsonPrimitive()) return new Parameter(null, fallback);
            if (!legacy && value instanceof JsonPrimitive p && p.isBoolean())
                throw in.expected("number or MoLang expression");
            var operand = ExpressionCodec.SCALAR.decode(in);
            return operand instanceof Expression.Constant number ? new Parameter(null, number.value())
                    : new Parameter((Expression.Script) operand, fallback);
        };
    }

    private record Definition(String type, Parameter input, Nodes nodes) {}
    private sealed interface Nodes permits ChainNodes, SimpleNodes {}
    private record ChainNodes(List<Node> points, boolean legacy) implements Nodes {}
    private record SimpleNodes(List<Parameter> values, Parameter range) implements Nodes {}

    private static final JsonDecoder<Float> COORDINATE = in -> {
        if (!in.value().isJsonPrimitive() || in.value().getAsJsonPrimitive().isBoolean()) throw in.expected("number");
        return JsonCodecs.NUMBER.decode(in);
    };
    private static final JsonDecoder<List<Node>> POINTS = Timeline.ordered(
            BedrockCodecs.FLOAT_KEY, JsonCodecs.INPUT, (key, time, in) -> {
                float center = in.get("value", COORDINATE, 0F), slope = in.get("slope", COORDINATE, 0F);
                return new Node(time, in.get("left_value", COORDINATE, center), in.get("right_value", COORDINATE, center),
                        in.get("left_slope", COORDINATE, slope), in.get("right_slope", COORDINATE, slope));
            });
    private static final Set<String> NODE_FIELDS = Set.of(
            "value", "left_value", "right_value", "slope", "left_slope", "right_slope");
    private static final Pattern LEGACY_TIME = Pattern.compile("[0-9.]+");
    private static final JsonDecoder<List<Node>> TYPED_POINTS = Timeline.ordered(
            BedrockCodecs.FLOAT_KEY, JsonCodecs.INPUT, (key, time, in) -> {
                for (String field : in.object().keySet()) {
                    if (!NODE_FIELDS.contains(field)) throw in.field(field).expected("Bézier node field");
                }
                var value = in.get("value", JsonCodecs.FLOAT, null);
                var slope = in.get("slope", JsonCodecs.FLOAT, null);
                float left = in.get("left_value", JsonCodecs.FLOAT, 0F);
                float right = in.get("right_value", JsonCodecs.FLOAT, 0F);
                float leftSlope = in.get("left_slope", JsonCodecs.FLOAT, 0F);
                float rightSlope = in.get("right_slope", JsonCodecs.FLOAT, 0F);
                return new Node(time, value == null ? left : value, value == null ? right : value,
                        slope == null ? leftSlope : slope, slope == null ? rightSlope : slope);
            }).when(value -> !(value instanceof JsonArray array && array.isEmpty()), in -> List.of());

    private enum Source { HOST, LEGACY, TYPED }
    private record TaggedNodes(String type, Nodes nodes) {}

    private static JsonDecoder<Definition> decoder(Source source) {
        boolean legacy = source == Source.LEGACY;
        var input = parameter(0, legacy);
        var range = parameter(1, legacy).defaulted("horizontal_range", new Parameter(null, 1));
        var simple = JsonDecoder.recordOf(input.list().required("nodes"), range, SimpleNodes::new);
        var controls = source == Source.TYPED
                ? input.list(4, Integer.MAX_VALUE).map(nodes -> nodes.subList(0, 4)) : input.listOfSize(4);
        var points = source == Source.TYPED ? TYPED_POINTS : POINTS;
        Map<String, JsonDecoder<? extends Nodes>> variants = Map.of(
                "linear", simple, "catmull_rom", simple,
                "bezier", JsonDecoder.recordOf(controls.required("nodes"), range, SimpleNodes::new),
                "bezier_chain", points.required("nodes").map(values -> new ChainNodes(values, legacy)));
        var operand = source == Source.TYPED ? input.required("input") : input.defaulted("input", new Parameter(null, 0));
        var definition = JsonDecoder.recordOf(operand, UnionCodec.dispatchedBy("type", variants, TaggedNodes::new),
                (parameter, tagged) -> new Definition(tagged.type, parameter, tagged.nodes));
        if (source == Source.HOST) return definition;
        return in -> {
            try {
                String type = in.get("type", JsonCodecs.STRING);
                if (!variants.containsKey(type) || legacy && !legacyNodes(type, in.raw("nodes"))) return null;
                return definition.decode(in);
            } catch (CodecException invalid) {
                // Older effects can still use siblings when a key fails FLOAT_KEY or another field is invalid.
                if (!legacy) throw invalid;
                return null;
            }
        };
    }

    private static final JsonDecoder<String> VARIABLE = JsonCodecs.STRING.normalized(name -> name.toLowerCase(Locale.ROOT))
            .validate(Pattern.compile("(?:variable|v)\\.[a-z_][a-z0-9_]*").asMatchPredicate(), "Invalid particle curve variable")
            .map(name -> name.substring(name.indexOf('.') + 1));

    /** Standalone dictionaries also support short aliases and numeric strings supplied by hosts. */
    public static final JsonDecoder<Definitions> DECODER = decoder(Source.HOST)
            .mapKeys(VARIABLE, JsonDecoder.Duplicate.REJECT).map(Definitions::new)
            .when(value -> value != null, in -> new Definitions(Map.of()));

    private static final FormatVersion TYPED = new FormatVersion(1, 20, 80);
    private static final JsonDecoder<Definition> LEGACY_CURVE = decoder(Source.LEGACY);
    private static final JsonDecoder<Definition> TYPED_CURVE = decoder(Source.TYPED);
    private static final Pattern OUTPUT = Pattern.compile("variable\\.[a-z_][a-z0-9_]*");

    static Definitions forEffect(JsonObject curves, String version) {
        if (version == null || curves.isEmpty()) return DECODER.decode(curves);
        var decoder = FormatVersion.parse(version).compareTo(TYPED) < 0 ? LEGACY_CURVE : TYPED_CURVE;
        var input = JsonInput.root(curves);
        var selected = new LinkedHashMap<String, Definition>();
        for (String name : curves.keySet()) {
            if (!OUTPUT.matcher(name).matches()) continue;
            var curve = input.get(name, decoder);
            if (curve != null) selected.put(name.substring("variable.".length()), curve);
        }
        return new Definitions(selected);
    }

    private static boolean legacyNodes(String type, JsonElement nodes) {
        if (!type.equals("bezier_chain")) {
            if (!(nodes instanceof JsonArray array)) return false;
            int size = array.size();
            return switch (type) {
                case "bezier" -> size == 4;
                case "catmull_rom" -> size >= 4;
                default -> size > 0;
            };
        }
        if (!(nodes instanceof JsonObject points)) return false;
        for (var entry : points.entrySet()) {
            if (!LEGACY_TIME.matcher(entry.getKey()).matches()) return false;
            if (!(entry.getValue() instanceof JsonObject node)) return false;
            if (node.size() < 2 || !NODE_FIELDS.containsAll(node.keySet())) return false;
            for (var value : node.entrySet()) {
                if (!(value.getValue() instanceof JsonPrimitive p && p.isNumber())) return false;
            }
        }
        return true;
    }

    private static <C> Curve<C> compileCurve(Definition definition, Compiler<C> compiler) throws IOException {
        var input = definition.input.bind(compiler);
        var nodes = definition.nodes;
        if (nodes instanceof ChainNodes chain) {
            var points = chain.points;
            final List<Segment> segments = new ArrayList<>();
            for (int index = 1; index < points.size(); index++) {
                final Node left = points.get(index - 1), right = points.get(index);
                segments.add(new Segment(left.time, right.time, left.right, right.left,
                        left.right + left.rightSlope / 3F, right.left - right.leftSlope / 3F));
            }
            return new Chain<>(input, List.copyOf(segments), chain.legacy);
        }
        final List<Input<C>> programs = new ArrayList<>();
        var simple = (SimpleNodes) nodes;
        for (var node : simple.values) programs.add(node.bind(compiler));
        return new Simple<>(definition.type, input, simple.range.bind(compiler), List.copyOf(programs));
    }

    private interface Curve<C> {
        Float sample(C environment);
    }

    private record Simple<C>(String type, Input<C> input, Input<C> range,
                          List<Input<C>> nodes) implements Curve<C> {
        @Override
        public Float sample(final C environment) {
            final float input = this.input.evaluate(environment);
            final float time = input / Math.max(Math.ulp(1F), this.range.evaluate(environment));
            final int size = this.nodes.size();
            if (this.type.equals("bezier")) {
                // Evaluate all four expressions before clamping so their side effects are preserved.
                final float last = this.node(3, environment), right = this.node(2, environment);
                final float left = this.node(1, environment), first = this.node(0, environment);
                if (time <= 0) return first;
                if (time >= 1) return last;
                return bezier(time, first, left, right, last);
            }
            final boolean catmull = this.type.equals("catmull_rom");
            if (size == 0 || catmull && size < 4) return 0F;
            if (time <= 0 || size == 1) return this.node(catmull ? 1 : 0, environment);
            if (time >= 1) return this.node(catmull ? size - 2 : size - 1, environment);
            final float scaled = time * (size - (catmull ? 3 : 1));
            final int index = (int) Math.floor(scaled);
            final float fraction = scaled - index;
            if (!catmull) {
                final float right = this.node(index + 1, environment), left = this.node(index, environment);
                return fraction * (right - left) + left;
            }
            final float a = this.node(index, environment), b = this.node(index + 1, environment);
            final float c = this.node(index + 2, environment), d = this.node(index + 3, environment);
            return ((((b - c) * 3F + (d - a)) * fraction + ((c * 4F - 5F * b + a + a) - d))
                    * fraction + (c - a)) * fraction * .5F + b;
        }

        private float node(final int index, final C environment) {
            return this.nodes.get(index).evaluate(environment);
        }
    }

    private record Node(float time, float left, float right, float leftSlope, float rightSlope) {}
    private record Segment(float start, float end, float left, float right, float leftControl, float rightControl) {}

    private record Chain<C>(Input<C> input, List<Segment> segments, boolean legacy) implements Curve<C> {
        @Override
        public Float sample(final C environment) {
            // Without a segment there is no value to assign.
            if (this.segments.isEmpty()) return null;
            final float time = this.input.evaluate(environment);
            if (time <= this.segments.get(0).start) return this.segments.get(0).left;
            var last = this.segments.get(this.segments.size() - 1);
            // Old effects clamp to the final value at the end of the first segment.
            if (time >= (legacy ? this.segments.get(0) : last).end) return last.right;
            for (final Segment segment : this.segments) {
                if (segment.start <= time && time <= segment.end) {
                    final float duration = segment.end - segment.start;
                    if (duration < Math.ulp(1F)) return segment.left;
                    final float fraction = (time - segment.start) / duration;
                    if (fraction <= 0) return segment.left;
                    if (fraction >= 1) return segment.right;
                    return bezier(fraction, segment.left, segment.leftControl, segment.rightControl, segment.right);
                }
            }
            return 0F;
        }
    }

    private static float bezier(final float time, final float first, final float left, final float right, final float last) {
        final float inverse = 1F - time, square = time * time, inverseSquare = inverse * inverse;
        final float leftTerm = time * 3F * inverseSquare * left;
        final float rightTerm = square * 3F * inverse * right;
        final float firstTerm = inverse * inverseSquare * first;
        return time * square * last + (rightTerm + (leftTerm + firstTerm));
    }
}
