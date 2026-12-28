package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Channel;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Frame;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Rotations;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Step;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Value;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.codec.KeyframeCodec;
import net.pistonmaster.cubeconverter.codec.Timeline;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;

import java.util.List;

public final class BoneTrackReader {
    private static final Components ZERO = uniform(0);
    private static final Components ONE = uniform(1);
    private final int limit;
    private final float maxTime;
    private final boolean playback;

    private BoneTrackReader(int limit, float maxTime, boolean playback) {
        if (limit < 1 || !(maxTime >= 0)) throw new IllegalArgumentException("Invalid channel limits");
        this.limit = limit;
        this.maxTime = maxTime;
        this.playback = playback;
    }

    private static Components uniform(float value) {
        var scalar = new Expression.Constant(value);
        return new Components(scalar, scalar, scalar);
    }

    public static final JsonCodec<Components> COMPONENTS = ExpressionReader.COMPONENTS;

    /** Standalone tracks accept the uniform-vector shorthand from the animation guide. */
    public static JsonDecoder<BoneTrack> decoder(int maxKeys, float maxTime) {
        return JsonDecoder.of(new BoneTrackReader(maxKeys, maxTime, false)::parse);
    }

    static JsonDecoder<BoneTrack> playback(int maxKeys, float maxTime) {
        return JsonDecoder.of(new BoneTrackReader(maxKeys, maxTime, true)::parse);
    }

    public static BoneTrack read(JsonObject bone, int maxKeys, float maxTime) {
        return decoder(maxKeys, maxTime).decode(bone);
    }

    private BoneTrack parse(JsonInput bone) {
        var relative = bone.get("relative_to", JsonCodecs.TEXT.singletonEntry(
                (key, value) -> key.equals("rotation") && value.equals("entity"))
                .validate(Boolean::booleanValue, "Invalid relative rotation"), false);
        return new BoneTrack(channel(bone.field("position"), ZERO, false), channel(bone.field("rotation"), ZERO, true),
                channel(bone.field("scale"), ONE, false), relative);
    }

    private Channel channel(JsonInput source, Components neutral, boolean rotation) {
        if (!(source.value() instanceof JsonObject)) {
            Value value = source.value() == null ? neutral : value(source, rotation, false);
            return new Channel(List.of(new Frame(0, value, value, false)));
        }

        var frames = new KeyframeCodec<Value, String>(input -> value(input, rotation, true),
                BedrockCodecs.INTERPOLATION, "linear");
        KeyframeCodec.Factory<Value, String, Frame> make = (time, pre, post, mode) ->
                new Frame(time, pre, post, mode.equals("catmullrom"));
        var keys = Timeline.frames(BedrockCodecs.TIME, time -> frames.partialFrame(time, make),
                limit, maxTime).decode(source);
        if (keys.stream().allMatch(key -> key.pre() != null && key.post() != null)) return new Channel(keys);

        Value missing = missingSide(keys, neutral);
        return new Channel(keys.stream().map(key -> new Frame(key.time(),
                key.pre() != null ? key.pre() : missing, key.post() != null ? key.post() : missing,
                key.spline(), key.post() != null)).toList());
    }

    // Bedrock collapses repeated linear constants before filling in omitted sides.
    private static Value missingSide(List<Frame> keys, Value neutral) {
        Value first = keys.get(0).pre() != null ? keys.get(0).pre() : keys.get(0).post();
        if (keys.size() == 1 || !(first instanceof Components vector)
                || !(vector.x() instanceof Expression.Constant) || !(vector.y() instanceof Expression.Constant)
                || !(vector.z() instanceof Expression.Constant)) return neutral;
        for (var key : keys) {
            if (key.spline() || key.pre() != null && !key.pre().equals(first)
                    || key.post() != null && !key.post().equals(first)) return neutral;
        }
        return first;
    }

    private static final JsonDecoder<Step> STEP = ExpressionReader.CODEC.singletonEntry(
            BedrockCodecs.ROTATION_AXIS, (axis, expression) -> new Step(axis.charAt(0), expression));

    private Value value(JsonInput source, boolean rotation, boolean timeline) {
        if (rotation && source.value() instanceof JsonArray values && !values.isEmpty() && values.get(0).isJsonObject())
            return new Rotations(STEP.list().decode(source));
        if (playback) {
            // The client expands scalars on direct channels only. Timed keys require a vector.
            if (source.value() instanceof JsonArray values) {
                if (values.size() != 3) throw source.expected("three components");
                for (int i = 0; i < 3; i++)
                    if (values.get(i).isJsonObject()) throw source.index(i).expected("number or Molang string");
            } else if (timeline) {
                throw source.expected("three components");
            }
        }
        return ExpressionReader.MOLANG_VEC3.decode(source);
    }
}
