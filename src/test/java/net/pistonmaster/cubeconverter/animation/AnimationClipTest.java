package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.codec.CodecException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AnimationClipTest {
    @Test
    void playbackAcceptsDirectScalarsButRejectsIncompleteChannelVectors() {
        var clip = read("""
                {"position":2,"scale":"q.anim_time","rotation":[{"X":15}]}
                """);
        var bone = clip.bones().get("body");
        assertEquals(new Expression.Constant(2), ((BoneTrack.Components) bone.position().frames().get(0).post()).y());
        assertEquals(new Expression.Script("q.anim_time"), ((BoneTrack.Components) bone.scale().frames().get(0).post()).z());
        assertEquals("$.bones.body.scale", assertThrows(CodecException.class,
                () -> read("{\"scale\":[2]}")).diagnostic().path());
        assertEquals("$.bones.body.position.1", assertThrows(CodecException.class, () -> read("""
                {"position":{"0":[0,0,0],"1":2}}
                """)).diagnostic().path());
        assertEquals("$.bones.body.rotation.1.pre", assertThrows(CodecException.class, () -> read("""
                {"rotation":{"1":{"pre":"q.speed","post":[0,45,0]}}}
                """)).diagnostic().path());
        assertEquals("$.bones.body.scale[0]", assertThrows(CodecException.class, () -> read("""
                {"scale":[{"expression":"0.5","version":1},1,1]}
                """)).diagnostic().path());
    }

    private static AnimationClip read(String body) {
        return AnimationClip.read(JsonParser.parseString("{\"bones\":{\"body\":" + body + "}}").getAsJsonObject(), 1, 4, 4, 10);
    }

    @Test
    void includesLateEffectsAndPreservesEqualTimeOrder() {
        var json = JsonParser.parseString("""
                {"timeline":{"2":["v.a=1;","v.b=2;"],"2.0":"v.c=3;","1":"v.d=4;"},
                 "sound_effects":{"3":{"effect":"step","locator":"foot"}},
                 "particle_effects":{"4":{"effect":"dust","bind_to_actor":false,"pre_effect_script":"v.x=1;"}}}
                """).getAsJsonObject();
        var clip = AnimationClip.read(json, 1, 4, 4, 10);
        assertEquals(4, clip.length());
        assertEquals("v.c=3;", clip.events().scripts().get(3).source());
        assertEquals("foot", clip.events().sounds().get(0).locator());
        assertFalse(clip.events().particles().get(0).attached());
        assertThrows(IllegalArgumentException.class, () -> AnimationClip.read(json, 1, 4, 3, 10));
    }

    @Test
    void invalidTrackNamesDiscardTheClipEvenWhenOtherBonesAreValid() {
        var valid = JsonParser.parseString("""
                {"bones":{"B.one-2":{"scale":1},"_3":{"position":[1,2,3]}}}
                """).getAsJsonObject();
        assertEquals(2, AnimationClip.read(valid, 2, 1, 0, 1).bones().size());
        for (String name : new String[]{"arm left", "a:bone", "Nöde", "hand!"}) {
            var clip = valid.deepCopy();
            clip.getAsJsonObject("bones").add(name, clip.getAsJsonObject("bones").remove("_3"));
            assertThrows(IllegalArgumentException.class, () -> AnimationClip.read(clip, 2, 1, 0, 1), name);
        }
    }
}
