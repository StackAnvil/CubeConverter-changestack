package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonParser;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ChannelSamplerTest {
    private static float sample(String channel, float time) {
        var track = BoneTrackReader.read(JsonParser.parseString("{\"scale\":" + channel + "}").getAsJsonObject(), 4, 4);
        return ChannelSampler.sample(track.scale(), time, new Vector3f(1), (v, current, t) ->
                v instanceof Expression.Constant c ? c.value() : t).x;
    }

    @Test
    void theStartingKeySelectsTheInterpolationMode() {
        String channel = """
                {"0":[0,0,0],"1":{"post":[1,1,1],"lerp_mode":"catmullrom"},"2":[0,0,0]}
                """;
        assertEquals(.5F, sample(channel, .5F));
        assertEquals(.625F, sample(channel, 1.5F));
        assertEquals(.296875F, sample(channel, 1.75F));
    }

    @Test
    void splineEndpointsContinueTheEdgeSlopeAndTwoKeysInterpolateLinearly() {
        assertEquals(.625F, sample("""
                {"0":{"post":[0,0,0],"lerp_mode":"catmullrom"},"1":[1,1,1],"2":[0,0,0]}
                """, .5F));
        assertEquals(.25F, sample("""
                {"0":{"post":[0,0,0],"lerp_mode":"catmullrom"},"1":[1,1,1]}
                """, .25F));
    }

    @Test
    void keyFrameLerpTimeCompletesAtAKeyAndStaysCompleteBeyondTheLastOne() {
        String channel = """
                {"0":[1,1,1],"1":["q.key_frame_lerp_time",1,1],"2":["q.key_frame_lerp_time",1,1]}
                """;
        assertEquals(1, sample(channel, 1));
        assertEquals(.25F, sample(channel, 1.25F));
        assertEquals(1, sample(channel, 2.5F));
        assertEquals(0, sample("""
                {"1":["q.key_frame_lerp_time",1,1]}
                """, 2));
    }

    @Test
    void aMissingLinearEndpointUsesTheChannelDefault() {
        String channel = """
                {"0":[0.25,1,1],"1":{"pre":[0.5,1,1]},"2":[0.75,1,1]}
                """;
        assertEquals(.375F, sample(channel, .5F));
        assertEquals(1, sample(channel, 1));
        assertEquals(.875F, sample(channel, 1.5F));
        assertEquals(.625F, sample("""
                {"0":[0.25,1,1],"1":{"post":[0.5,1,1]},"2":[0.75,1,1]}
                """, .5F));
    }

    @Test
    void splineControlPointsUsePostValuesOnBothSidesOfAJump() {
        assertEquals(.640625F, sample("""
                {"0":[0.25,1,1],"1":{"post":[0.5,1,1],"lerp_mode":"catmullrom"},
                 "2":{"pre":[0.5,1,1],"post":[0.75,1,1]},"3":[0.75,1,1]}
                """, 1.5F));
        assertEquals(.625F, sample("""
                {"0":{"pre":[0.25,1,1],"post":[0.5,1,1]},"1":{"post":[0.5,1,1],"lerp_mode":"catmullrom"},
                 "2":[0.75,1,1],"3":{"pre":[0.5,1,1],"post":[0.75,1,1]}}
                """, 1.5F));
    }

    @Test
    void aSplineWithoutAnOutgoingSegmentHasNoCoefficients() {
        String channel = """
                {"0":[0.5,1,1],"1":{"pre":[0.25,1,1],"post":[0.75,1,1],"lerp_mode":"catmullrom"}}
                """;
        assertEquals(.375F, sample(channel, .5F));
        assertEquals(0, sample(channel, 1));
        assertEquals(0, sample(channel, 2));
        assertEquals(.75F, sample("""
                {"1":{"post":[0.75,1,1],"lerp_mode":"catmullrom"}}
                """, 2));
    }

    @Test
    void aMissingOrDynamicSplinePointContributesTheZeroVector() {
        assertEquals(.09375F, sample("""
                {"0":{"post":[0.25,1,1],"lerp_mode":"catmullrom"},"1":{"pre":[0.75,1,1]},"2":[0.25,1,1]}
                """, .5F));
        assertEquals(.09375F, sample("""
                {"0":{"post":[0.25,1,1],"lerp_mode":"catmullrom"},"1":[0.75,"q.anim_time",1],"2":[0.25,1,1]}
                """, .5F));
    }

    @Test
    void identicalLinearKeysStayConstantAcrossAnOmittedEndpoint() {
        assertEquals(.25F, sample("""
                {"0":[0.25,1,1],"1":{"pre":[0.25,1,1]}}
                """, 1.5F));
        assertEquals(.25F, sample("""
                {"0":[0.25,1,1],"1":{"post":[0.25,1,1]}}
                """, .5F));
    }

    @Test
    void mixedCaseRotationStepsAndInterpolationNamesWork() {
        var track = BoneTrackReader.read(JsonParser.parseString("""
                {"rotation":[{"X":15},{"x":30}],
                 "scale":{"0":{"post":[0,1,1],"lerp_mode":"CatmullRom"},"1":[1,1,1],"2":[0,1,1]}}
                """).getAsJsonObject(), 4, 4);
        ChannelSampler.Evaluator numbers = (v, current, t) -> ((Expression.Constant) v).value();
        assertEquals(45, ChannelSampler.sample(track.rotation(), 0, new Vector3f(), numbers).x, .0001F);
        assertEquals(.625F, ChannelSampler.sample(track.scale(), .5F, new Vector3f(1), numbers).x);
    }

    @Test
    void samplesTheCorrectSideOfAJump() {
        var track = BoneTrackReader.read(JsonParser.parseString("""
                {"position":{"0":0,"1":{"pre":4,"post":9},"2":"q.key_frame_lerp_time"}}
                """).getAsJsonObject(), 4, 3);
        ChannelSampler.Evaluator eval = (v, current, t) -> v instanceof Expression.Constant c ? c.value() : t;
        var origin = new Vector3f();
        assertEquals(2, ChannelSampler.sample(track.position(), .5F, origin, eval).x);
        assertEquals(9, ChannelSampler.sample(track.position(), 1, origin, eval).x);
        assertEquals(4.75F, ChannelSampler.sample(track.position(), 1.5F, origin, eval).x);
    }
}
