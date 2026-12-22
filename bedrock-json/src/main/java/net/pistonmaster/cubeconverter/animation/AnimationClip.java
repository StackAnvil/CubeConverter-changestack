package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Map;

/** One named animation's body. Length is in seconds, zero for an untimed static pose. */
public record AnimationClip(AnimationTiming timing, Map<String, BoneTrack> bones, AnimationEvents events, float length) {
    public static AnimationClip read(JsonObject source, int maxBones, int maxKeys, int maxEvents, float maxTime) {
        var input = JsonInput.root(source);
        var timing = AnimationTimingReader.DECODER.decode(input);
        var events = AnimationEvents.read(source, false, maxEvents, maxTime);
        if (input.has("bones") && input.field("bones").object().size() > maxBones)
            throw new IllegalArgumentException("Too many bones");
        var bones = input.members("bones", BoneTrackReader.decoder(maxKeys, maxTime));
        float end = events.end();
        for (var bone : bones.values())
            end = Math.max(end, Math.max(bone.position().end(), Math.max(bone.rotation().end(), bone.scale().end())));
        float length = timing.duration() == null ? end : timing.duration();
        if (!(length <= maxTime)) throw new IllegalArgumentException("Animation exceeds duration limit");
        return new AnimationClip(timing, bones, events, length);
    }
}
