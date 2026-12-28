package net.pistonmaster.cubeconverter.geometry;

import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;

public final class PoseTransforms {
    private PoseTransforms() {}

    /** Append local translation, ZYX rotation in radians and scale to the supplied parent. */
    public static Matrix4f compose(Matrix4f parent, float x, float y, float z, float rx, float ry, float rz,
                                   float sx, float sy, float sz, boolean entityRelative) {
        parent.translate(x, y, z);
        if (entityRelative) parent.translation(parent.m30(), parent.m31(), parent.m32());
        // Reconstructing cosine from a rounded sine collapses nearby rotations to one quarter turn.
        float cx = (float) Math.cos(rx), cy = (float) Math.cos(ry), cz = (float) Math.cos(rz);
        float ax = (float) Math.sin(rx), ay = (float) Math.sin(ry), az = (float) Math.sin(rz);
        return parent.mul3x3(cz * cy, az * cy, -ay,
                cz * ay * ax - az * cx, az * ay * ax + cz * cx, cy * ax,
                cz * ay * cx + az * ax, az * ay * cx - cz * ax, cy * cx).scale(sx, sy, sz);
    }

    /** Pivot-relative attachment in Y-down renderer coordinates. Returns null for a collapsed scale-free axis. */
    public record Attachment(float x, float y, float z, float rotationX, float rotationY, float rotationZ,
                             boolean ignoreScale) {
        public Matrix4f transform(Matrix4fc bone) {
            var result = new Matrix4f(bone).translate(x, y, z).rotateZYX((float) Math.toRadians(rotationZ),
                    (float) Math.toRadians(rotationY), (float) Math.toRadians(rotationX));
            if (!ignoreScale) return result;
            var scale = result.getScale(new Vector3f());
            if (!scale.isFinite() || scale.x == 0 || scale.y == 0 || scale.z == 0) return null;
            return result.scale(1 / scale.x, 1 / scale.y, 1 / scale.z);
        }
    }
}
