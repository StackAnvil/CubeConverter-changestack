package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonObject;

import java.util.List;

/** Bedrock pre/post keyframes. A missing endpoint inherits its partner, including shorthand values. */
public record KeyframeCodec<V, M>(JsonDecoder<V> value, JsonDecoder<M> interpolation, M linear) {
    @FunctionalInterface
    public interface Factory<V, M, F> {
        F create(float time, V before, V after, M mode);
    }

    public <F> JsonDecoder<F> frame(float time, Factory<V, M, F> make) {
        return partialFrame(time, (t, pre, post, mode) ->
                make.create(t, pre == null ? post : pre, post == null ? pre : post, mode));
    }

    /** Pass omitted sides to the factory as null so the channel can supply its own defaults. */
    public <F> JsonDecoder<F> partialFrame(float time, Factory<V, M, F> make) {
        return in -> {
            if (!(in.value() instanceof JsonObject)) {
                V sample = value.decode(in);
                return make.create(time, sample, sample, linear);
            }
            if (!in.has("pre") && !in.has("post")) throw new CodecException(in.path(), "Empty keyframe");
            return make.create(time, in.get("pre", value, null), in.get("post", value, null),
                    in.get("lerp_mode", interpolation, linear));
        };
    }

    public <F> JsonDecoder<List<F>> timeline(JsonDecoder<Float> keys, int limit, float maxTime, Factory<V, M, F> make) {
        return Timeline.frames(keys, time -> frame(time, make), limit, maxTime);
    }
}
