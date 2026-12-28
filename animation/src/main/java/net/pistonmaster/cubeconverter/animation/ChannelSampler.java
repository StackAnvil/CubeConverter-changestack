package net.pistonmaster.cubeconverter.animation;

import org.joml.Matrix3f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class ChannelSampler {
    private ChannelSampler() {}

    @FunctionalInterface
    public interface Evaluator {
        float evaluate(Expression expression, float current, float fraction);
    }

    /** Resolve a folded numeric literal or return NaN if the script needs runtime input. */
    @FunctionalInterface
    public interface Constants {
        float resolve(Expression.Script script);
    }

    private static float literal(Expression.Script script) {
        try {
            return Float.parseFloat(script.source());
        } catch (NumberFormatException ignored) {
            return Float.NaN;
        }
    }

    public static Vector3f sample(BoneTrack.Channel channel, float time, Vector3fc current, Evaluator evaluator) {
        return sample(channel, time, current, evaluator, ChannelSampler::literal);
    }

    public static Vector3f sample(BoneTrack.Channel channel, float time, Vector3fc current, Evaluator evaluator,
                                  Constants constants) {
        if (!Float.isFinite(time)) throw new IllegalArgumentException("Invalid sample time");
        var keys = channel.frames();
        int low = 0, high = keys.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (keys.get(middle).time() <= time) low = middle + 1;
            else high = middle;
        }
        if (low == 0) return evaluate(keys.get(0).pre(), current, 0, evaluator);
        var left = keys.get(low - 1);
        if (low == 1 && (keys.size() == 1 || time == left.time())) return evaluate(left.post(), current, 0, evaluator);
        if (low == keys.size()) {
            // A final spline key has no outgoing segment and therefore no coefficients.
            return left.spline() ? new Vector3f() : evaluate(left.post(), current, 1, evaluator);
        }
        var right = keys.get(low);
        float t = (time - left.time()) / (right.time() - left.time());
        if (!left.spline()) {
            if (time == left.time()) return evaluate(left.post(), current, 1, evaluator);
            return evaluate(left.post(), current, t, evaluator).lerp(evaluate(right.pre(), current, t, evaluator), t);
        }
        var b = control(left, constants);
        if (time == left.time()) return b;
        var c = control(right, constants);
        var a = low > 1 ? control(keys.get(low - 2), constants) : new Vector3f(b).sub(c).add(b);
        var d = low + 1 < keys.size() ? control(keys.get(low + 1), constants) : new Vector3f(c).sub(b).add(c);
        return b.set(spline(a.x, b.x, c.x, d.x, t), spline(a.y, b.y, c.y, d.y, t), spline(a.z, b.z, c.z, d.z, t));
    }

    // Cubic coefficients use constant post vectors, even on the incoming side of a jump.
    private static Vector3f control(BoneTrack.Frame frame, Constants constants) {
        if (!frame.hasPost() || !(frame.post() instanceof BoneTrack.Components v)) return new Vector3f();
        var point = new Vector3f(constant(v.x(), constants), constant(v.y(), constants), constant(v.z(), constants));
        return point.isFinite() ? point : point.zero();
    }

    private static float constant(Expression expression, Constants constants) {
        return expression instanceof Expression.Constant number ? number.value() : constants.resolve((Expression.Script) expression);
    }

    private static float spline(float a, float b, float c, float d, float t) {
        return .5F * (2*b + (c-a)*t + (2*a-5*b+4*c-d)*t*t + (3*b-a-3*c+d)*t*t*t);
    }

    private static Vector3f evaluate(BoneTrack.Value value, Vector3fc current, float t, Evaluator evaluator) {
        if (value instanceof BoneTrack.Components v) {
            return new Vector3f(evaluator.evaluate(v.x(), current.x(), t), evaluator.evaluate(v.y(), current.y(), t),
                    evaluator.evaluate(v.z(), current.z(), t));
        }
        var matrix = new Matrix3f();
        for (var step : ((BoneTrack.Rotations) value).steps()) {
            float angle = (float) Math.toRadians(evaluator.evaluate(step.angle(), current.get(step.axis() - 'x'), t));
            switch (step.axis()) {
                case 'x' -> matrix.rotateX(angle);
                case 'y' -> matrix.rotateY(angle);
                case 'z' -> matrix.rotateZ(angle);
                default -> throw new IllegalArgumentException("Unknown rotation axis");
            }
        }
        return matrix.getEulerAnglesZYX(new Vector3f()).mul((float) (180 / Math.PI));
    }
}
