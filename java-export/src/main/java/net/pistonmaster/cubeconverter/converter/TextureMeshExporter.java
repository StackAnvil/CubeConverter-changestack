package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry.TextureMesh;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.TextureMeshExtruder;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.element.UVMap;

import java.util.List;

public final class TextureMeshExporter {
    private TextureMeshExporter() {}

    /**
     * Expand the visible texture meshes of one bone without mutating its authored cubes.
     * The limit counts all generated cubes, including one cutout for each missing sprite.
     */
    public static Iterable<Cube> cubes(Bone bone, ExportGeometry geometry, int limit) {
        return cubes(bone, geometry, limit, false);
    }

    /**
     * Expand only resolved sprite masks. Leave the faces unbound so the actor's
     * render controller can choose the material and texture for each layer.
     */
    public static Iterable<Cube> layerCubes(Bone bone, ExportGeometry geometry, int limit) {
        return cubes(bone, geometry, limit, true);
    }

    private static Iterable<Cube> cubes(Bone bone, ExportGeometry geometry, int limit, boolean layer) {
        if (limit < 0) throw new IllegalArgumentException("Negative texture mesh limit");
        if (bone.getGeometry().neverRender()) return List.of();
        Bone target = new Bone(bone.getName(), Vec3.zero(), Vec3.zero());
        append(target, bone.getGeometry().textureMeshes(), geometry, limit, layer);
        return target.getCubes().values();
    }

    static void append(Bone parent, ExportGeometry geometry) {
        append(parent, parent.getGeometry().textureMeshes(), geometry, Integer.MAX_VALUE, false);
    }

    private static void append(Bone parent, List<TextureMesh> meshes, ExportGeometry geometry, int remaining,
                               boolean layer) {
        float width = geometry.textureSize().getX();
        float height = geometry.textureSize().getY();
        int index = parent.getCubes().size();
        for (TextureMesh mesh : meshes) {
            var sprite = geometry.textureMeshSprites().get(mesh.texture());
            if (sprite == null) {
                if (layer) continue;
                if (remaining == 0) throw new IllegalArgumentException("Too many texture mesh voxels");
                remaining--;
                UVMap map = UVMap.fromPerfaceUV(new JsonObject());
                map.getUvMap().put(Direction.UP, new Float[]{width, 0F, 0F, height});
                map.getUvMap().put(Direction.DOWN, new Float[]{width, height, 0F, 0F});
                float depth = mesh.usePixelDepth() ? Math.max(width, height) / 16F : 1F;
                index = append(parent, index, mesh, mesh.position().subtract(mesh.localPivot()),
                        mesh.scale().multiply(width, depth, height), map, mesh.texture());
                continue;
            }
            for (var voxel : TextureMeshExtruder.extrude(mesh, width, height, sprite.width(), sprite.height(),
                    sprite.alpha(), remaining)) {
                remaining--;
                UVMap map = UVMap.fromPerfaceUV(new JsonObject());
                for (Direction side : Direction.values())
                    map.getUvMap().put(side, new Float[]{voxel.u(), voxel.v(), voxel.u(), voxel.v()});
                index = append(parent, index, mesh, voxel.origin(), voxel.size(), map, layer ? null : mesh.texture());
            }
        }
    }

    private static int append(Bone parent, int index, TextureMesh mesh, Vec3 position, Vec3 size, UVMap map,
                              String material) {
        if (material != null) map.getUvMap().keySet().forEach(side -> map.getMaterialInstances().put(side, material));
        Cube cube = new Cube(mesh.position().clone(), position, size, mesh.rotation().clone(), false, map);
        cube.setParent(parent.getName());
        while (parent.getCubes().containsKey(index)) index++;
        parent.getCubes().put(index, cube);
        return index + 1;
    }
}
