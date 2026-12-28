package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.model.GeometryQueries;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.molang.runtime.ExecutionContext;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.JavaValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.resource.BedrockNames;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The queryable model and the last complete pose, before entity and display scaling. */
final class BoneQueries {
    private final Map<String, Bone> bones = new HashMap<>();
    private Map<String, GeometryQueries.Pivot> pivots = Map.of();
    private Map<String, GeometryQueries.Pivot> offsets = Map.of();
    // During initialize only the static bone data is available. The renderer binds pivots and locators later.
    boolean initializing;
    private BedrockGeometryModel model;
    private Map<Bone, Matrix4f> pose = Map.of();

    BoneQueries(MutableObjectBinding queries, ObjectValue context) {
        queries.set("get_default_bone_pivot", (Function<Object>) (ctx, args) -> coordinate(pivots, args));
        queries.set("get_locator_offset", new LocatorQuery());
        queries.set("get_root_locator_offset", (Function<Object>) (ctx, args) -> {
            if (context.get("owning_entity") instanceof JavaValue owner && owner.value() instanceof Scope scope
                    && scope.get("query") instanceof ObjectValue root
                    && root.get("get_locator_offset") instanceof LocatorQuery query) {
                return query.evaluate(ctx, args);
            }
            return coordinate(offsets, args);
        });
        queries.set("bone_origin", (Function<Object>) (ctx, args) -> {
            var bone = bone(args);
            return vector(bone == null ? Vec3.zero() : GeometryQueries.origin(bone));
        });
        queries.set("bone_rotation", (Function<Object>) (ctx, args) -> {
            var bone = bone(args);
            return vector(bone == null ? Vec3.zero() : GeometryQueries.rotation(bone));
        });
        queries.set("bone_aabb", (Function<Object>) (ctx, args) -> bounds(bone(args)));
        queries.set("bone_orientation_matrix", (Function<Object>) (ctx, args) -> new Orientation(matrix(bone(args))));
        queries.set("bone_orientation_trs", (Function<Object>) (ctx, args) -> decompose(matrix(bone(args))));
    }

    /** Matrices have no named fields and evaluate to zero in scalar conditions. */
    record Orientation(Matrix4f matrix) implements ObjectValue {
        @Override
        public ObjectProperty getProperty(String name) { return null; }
    }

    private final class LocatorQuery implements Function<Object> {
        @Override
        public Value evaluate(ExecutionContext<Object> context, Arguments args) {
            return coordinate(offsets, args);
        }
    }

    private Value coordinate(Map<String, GeometryQueries.Pivot> values, Function.Arguments args) {
        if (initializing || args.length() != 2) return Value.nil();
        var name = args.next().eval();
        var axis = args.next().eval();
        if (name == null || !name.isString() || axis == null) return Value.nil();
        return Value.of(GeometryQueries.pivot(values, List.of(name.getAsString(),
                axis.isString() ? axis.getAsString() : axis.getAsNumber())));
    }

    void select(BedrockGeometryModel geometry) {
        if (geometry == model) return;
        model = geometry;
        bones.clear();
        for (var bone : geometry.bones()) bones.put(BedrockNames.lowercase(bone.getName()), bone);
        pivots = GeometryQueries.pivots(geometry);
        offsets = GeometryQueries.locatorOffsets(geometry);
        reset();
    }

    void reset() { pose = Map.of(); }

    void capture(BedrockGeometryModel geometry, Map<Bone, Matrix4f> matrices) {
        if (geometry == model) pose = matrices;
    }

    private Bone bone(Function.Arguments args) {
        if (args.length() != 1) return null;
        var name = args.next().eval();
        return name != null && name.isString() ? bones.get(name.getAsString()) : null;
    }

    private static Value vector(Vec3 v) { return vector(v.getX(), v.getY(), v.getZ()); }

    private static Value vector(float x, float y, float z) {
        var result = new MutableObjectBinding();
        result.set("x", Value.of(x));
        result.set("y", Value.of(y));
        result.set("z", Value.of(z));
        result.block();
        return result;
    }

    private static Value bounds(Bone bone) {
        var box = bone == null ? null : GeometryQueries.bounds(bone);
        var result = new MutableObjectBinding();
        result.set("min", box == null ? vector(0, 0, 0) : vector(box.minX(), box.minY(), box.minZ()));
        result.set("max", box == null ? vector(0, 0, 0) : vector(box.maxX(), box.maxY(), box.maxZ()));
        result.block();
        return result;
    }

    private Matrix4f matrix(Bone bone) {
        if (bone == null || !pose.containsKey(bone)) return new Matrix4f();
        var pivot = bone.getPivot();
        return new Matrix4f(pose.get(bone)).translate(pivot.getX(), pivot.getY(), pivot.getZ());
    }

    private static float modelAngle(float radians) {
        float degrees = -radians * (180 / (float) Math.PI);
        return degrees == -180 ? 180 : degrees;
    }

    private static Value decompose(Matrix4f matrix) {
        var scale = matrix.getScale(new Vector3f());
        // A collapsed basis has no rotation. Molang can test these fields for NaN.
        var angles = matrix.getUnnormalizedRotation(new Quaternionf()).getEulerAnglesZYX(new Vector3f());
        // At a Y quarter turn the quaternion can lose the sign of the projected basis.
        // Resolve the X and Z branches from the original columns, including a positive half turn.
        if (scale.x > 0 && scale.y > 0 && scale.z > 0
                && Math.abs(matrix.m00()) + Math.abs(matrix.m01()) <= Math.ulp(1F) * scale.x) {
            angles.x = -(float) Math.atan2(0F - matrix.m12() / scale.y, matrix.m22() / scale.z);
            angles.z = -(float) Math.atan2(0F - matrix.m01(), matrix.m00());
        }

        var result = new MutableObjectBinding();
        result.set("t", vector(matrix.m30(), matrix.m31(), matrix.m32()));
        result.set("r", vector(modelAngle(angles.x), modelAngle(-angles.y), modelAngle(angles.z)));
        result.set("s", vector(scale.x, scale.y, scale.z));
        result.block();
        return result;
    }
}
