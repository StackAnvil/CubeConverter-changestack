package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Channel;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Components;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Frame;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Rotations;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Step;
import net.pistonmaster.cubeconverter.animation.BoneTrack.Value;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Comparator;
import java.util.List;

public final class BoneTrackReader {
    private BoneTrackReader() {}

    public static final JsonCodec<Components> COMPONENTS = JsonCodec.tuple(
            ExpressionReader.CODEC, Components::x, ExpressionReader.CODEC, Components::y,
            ExpressionReader.CODEC, Components::z, Components::new);

    public static JsonDecoder<BoneTrack> decoder(int maxKeys, float maxTime) {
        return JsonDecoder.of(input -> parse(input, maxKeys, maxTime));
    }

    public static BoneTrack read(JsonObject bone, int maxKeys, float maxTime) {
        return decoder(maxKeys, maxTime).decode(bone);
    }

    private static BoneTrack parse(JsonInput bone, int maxKeys, float maxTime) {
        var relative = bone.object().getAsJsonObject("relative_to");
        if (relative != null && (relative.size() != 1 || !relative.has("rotation")
                || !"entity".equals(relative.get("rotation").getAsString())))
            throw new IllegalArgumentException("Invalid relative rotation");
        return new BoneTrack(channel(bone.field("position"), 0, false, maxKeys, maxTime),
                channel(bone.field("rotation"), 0, true, maxKeys, maxTime),
                channel(bone.field("scale"), 1, false, maxKeys, maxTime), relative != null);
    }

    private static Channel channel(JsonInput source, int fallback, boolean rotation, int limit, float maxTime) {
        if (limit < 1 || !(maxTime >= 0)) throw new IllegalArgumentException("Invalid channel limits");
        if (!(source.value() instanceof JsonObject keys)) {
            var constant = value(source, fallback, rotation);
            return new Channel(List.of(new Frame(0, constant, constant, false)));
        }
        if (keys.size() > limit) throw new CodecException(source.path(), "Too many keyframes");
        var frames = JsonCodecs.INPUT.entries((key, item) -> {
            float time = Float.parseFloat(key);
            if (time > maxTime) throw new CodecException(item.path(), "Keyframe exceeds time limit");
            return frame(item, time, fallback, rotation);
        }).decode(source);
        return new Channel(frames.stream().sorted(Comparator.comparingDouble(Frame::time)).toList());
    }

    private static final JsonDecoder<String> MODE = JsonCodecs.STRING.validate(
            mode -> mode.equals("linear") || mode.equals("catmullrom"), "Unknown interpolation");

    private static Frame frame(JsonInput item, float time, float fallback, boolean rotation) {
        if (!(item.value() instanceof JsonObject key)) {
            var value = value(item, fallback, rotation);
            return new Frame(time, value, value, false);
        }
        if (!key.has("pre") && !key.has("post")) throw new CodecException(item.path(), "Empty keyframe");
        var pre = value(item.field(key.has("pre") ? "pre" : "post"), fallback, rotation);
        var post = key.has("pre") && key.has("post") ? value(item.field("post"), fallback, rotation) : pre;
        String mode = item.get("lerp_mode", MODE, "linear");
        return new Frame(time, pre, post, mode.equals("catmullrom"));
    }

    private static final JsonDecoder<Step> STEP = input -> {
        var step = input.object();
        if (step.size() != 1) throw input.expected("one rotation axis");
        var axis = step.keySet().iterator().next();
        if (axis.length() != 1 || !"xyz".contains(axis)) throw input.expected("x, y or z rotation");
        return new Step(axis.charAt(0), input.get(axis, ExpressionReader.CODEC));
    };

    private static Value value(JsonInput source, float fallback, boolean rotation) {
        if (source.value() instanceof JsonArray values) {
            if (rotation && !values.isEmpty() && values.get(0).isJsonObject())
                return new Rotations(STEP.list().decode(source));
            if (values.size() == 3) return COMPONENTS.decode(source);
            if (values.size() != 1) throw source.expected("one or three components");
            source = source.index(0);
        }
        var scalar = source.value() == null ? new Expression.Constant(fallback) : ExpressionReader.CODEC.decode(source);
        return new Components(scalar, scalar, scalar);
    }
}
