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

package net.pistonmaster.cubeconverter.model;

import net.pistonmaster.cubeconverter.geometry.PoseTransforms;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.GeometryBounds;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.resource.BedrockNames;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Native model coordinates before animation or display transforms. */
public final class GeometryQueries {
    private GeometryQueries() {}

    public static Map<String, Pivot> pivots(BedrockGeometryModel geometry) {
        final Map<String, Pivot> pivots = new HashMap<>();
        for (final var bone : geometry.bones()) {
            final var pivot = bone.getPivot();
            pivots.put(BedrockNames.lowercase(bone.getName()), new Pivot(pivot.getX(), pivot.getY(), pivot.getZ()));
        }
        return Map.copyOf(pivots);
    }

    /** Native locator offsets are relative to the owning bone's rest pivot in model coordinates. */
    public static Map<String, Pivot> locatorOffsets(BedrockGeometryModel geometry) {
        final Map<String, Pivot> offsets = new HashMap<>();
        for (final var bone : geometry.bones()) {
            final var pivot = bone.getPivot();
            bone.getGeometry().locators().forEach((name, locator) -> {
                final var offset = locator.offset().subtract(pivot);
                offsets.putIfAbsent(name, new Pivot(offset.getX(), offset.getY(), offset.getZ()));
            });
        }
        return Map.copyOf(offsets);
    }

    /** Unlike the default pivot query, bone_origin measures Y down from model height 24. */
    public static Vec3 origin(final Bone bone) {
        final var pivot = bone.getPivot();
        return new Vec3(pivot.getX(), 24 - pivot.getY(), pivot.getZ());
    }

    /** Bedrock stores the rest rotation in radians and converts back to degrees for Molang. */
    public static Vec3 rotation(final Bone bone) {
        final var rotation = bone.getRotation().clone();
        rotation.scale((float) Math.PI / 180);
        rotation.scale(180 / (float) Math.PI);
        return rotation;
    }

    /** Bone-local face vertices include cube rotations and inflation, but exclude the bone's pose. */
    public static GeometryBounds bounds(final Bone bone) {
        final var pivot = bone.getPivot();
        final var min = new Vector3f();
        final var max = new Vector3f();
        final var point = new Vector3f();
        final var rotation = new Matrix4f();
        for (final var cube : bone.getCubes().values()) {
            final var origin = cube.getPosition();
            final var size = cube.getSize();
            final var angle = cube.getRotation();
            final boolean rotated = !angle.isZero();
            final var center = rotated ? cube.getPivot() : pivot;
            final float inflate = cube.getInflate();
            final var faces = cube.getUvMap() == null ? null : cube.getUvMap().getUvMap();
            if (rotated) {
                final float radians = (float) Math.PI / 180;
                PoseTransforms.compose(rotation.identity(), center.getX() - pivot.getX(), pivot.getY() - center.getY(),
                        center.getZ() - pivot.getZ(), angle.getX() * radians, angle.getY() * radians,
                        angle.getZ() * radians, 1, 1, 1, false);
            }
            for (int corner = 0; corner < 8; corner++) {
                final boolean x = (corner & 1) != 0, y = (corner & 2) != 0, z = (corner & 4) != 0;
                // A corner belongs to three faces. Omitted faces contribute no vertices.
                if (faces != null && faces.get(x != cube.isMirror() ? Direction.WEST : Direction.EAST) == null
                        && faces.get(y ? Direction.UP : Direction.DOWN) == null
                        && faces.get(z ? Direction.SOUTH : Direction.NORTH) == null) continue;
                point.set(x ? origin.getX() + size.getX() + inflate : origin.getX() - inflate,
                        y ? origin.getY() + size.getY() + inflate : origin.getY() - inflate,
                        z ? origin.getZ() + size.getZ() + inflate : origin.getZ() - inflate);
                point.set(point.x - center.getX(), center.getY() - point.y, point.z - center.getZ());
                if (rotated) rotation.transformPosition(point);
                min.min(point);
                max.max(point);
            }
        }
        return new GeometryBounds(min.x, min.y, min.z, max.x, max.y, max.z);
    }

    public static float pivot(final Map<String, Pivot> pivots, final List<?> arguments) {
        if (arguments.size() != 2 || !(arguments.get(0) instanceof String name)) return 0;
        final Pivot pivot = pivots.get(name);
        if (pivot == null) return 0;
        final Object argument = arguments.get(1);
        final int axis;
        if (argument instanceof Number number) {
            final float value = number.floatValue();
            // Native converts float to signed 64-bit, then tests the low unsigned 32 bits.
            axis = Float.isNaN(value) || value >= 0x1p63F || value < -0x1p63F ? 0 : (int) (long) value;
        } else if (argument instanceof String axisName) {
            axis = switch (axisName) {
                case "x" -> 0;
                case "y" -> 1;
                case "z" -> 2;
                default -> -1;
            };
        } else {
            return 0;
        }
        return switch (axis) {
            case 0 -> pivot.x();
            case 1 -> pivot.y();
            case 2 -> pivot.z();
            default -> 0;
        };
    }

    public record Pivot(float x, float y, float z) {
    }
}
