package net.pistonmaster.cubeconverter.converter;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.model.element.BoneGeometry.Vertex;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.util.element.Direction;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import org.joml.Matrix3d;
import org.joml.Vector3d;

final class PolygonExporter {
    static void append(Bone parent, Vec2 texture, boolean split) {
        if (parent.getGeometry().neverRender()) return;
        for (var polygon : parent.getGeometry().projectedPolygons(texture.getX(), texture.getY())) {
            Vertex a = polygon.get(0), b = polygon.get(1), c = polygon.get(2);
            if (polygon.size() == 4) {
                Vertex d = polygon.get(3);
                // Align rectangular faces to U without changing the diagonal of a non-rectangular quad.
                if (rectangle(a, b, c, d)) {
                    emit(parent, texture, split, a, b, d, true);
                    continue;
                }
                if (rectangle(b, c, d, a)) {
                    emit(parent, texture, split, b, c, a, true);
                    continue;
                }
                triangle(parent, texture, split, a, c, d);
            }
            triangle(parent, texture, split, a, b, c);
        }
    }

    private static boolean rectangle(Vertex a, Vertex b, Vertex c, Vertex d) {
        if (a.v() != b.v() || c.v() != d.v() || a.u() != d.u() || b.u() != c.u()) return false;
        Vector3d ab = edge(a, b), ad = edge(a, d);
        return Math.abs(ab.dot(ad)) < 1E-6 && ab.distanceSquared(edge(d, c)) < 1E-12;
    }

    private static void triangle(Bone parent, Vec2 texture, boolean split, Vertex a, Vertex b, Vertex c) {
        // Align rows with the edge that changes V least, independent of the first vertex.
        float ab = Math.abs(a.v() - b.v()), bc = Math.abs(b.v() - c.v()), ca = Math.abs(c.v() - a.v());
        if (ab <= bc && ab <= ca) emit(parent, texture, split, a, b, c, false);
        else if (bc <= ca) emit(parent, texture, split, b, c, a, false);
        else emit(parent, texture, split, c, a, b, false);
    }

    private static Vector3d edge(Vertex a, Vertex b) {
        Vec3 delta = b.position().subtract(a.position());
        return new Vector3d(delta.getX(), delta.getY(), delta.getZ());
    }

    private static void emit(Bone parent, Vec2 texture, boolean split, Vertex a, Vertex b, Vertex c, boolean rectangle) {
        Vector3d x = edge(a, b), ac = edge(a, c);
        Vector3d normal = x.cross(ac, new Vector3d());
        if (normal.lengthSquared() < 1E-16) return;
        double width = x.length();
        x.normalize();
        Vector3d y = normal.normalize().cross(x, new Vector3d());
        double height = ac.dot(y);
        Matrix3d basis = new Matrix3d().setColumn(0, x).setColumn(1, y).setColumn(2, normal);
        // Split models apply XYZ in model space. Single models reflect X and apply ZYX.
        Vector3d angles = split ? basis.getEulerAnglesXYZ(new Vector3d()) : basis.getEulerAnglesZYX(new Vector3d());
        angles.mul(180 / Math.PI);
        Vec3 rotation = new Vec3((float) (split ? angles.x : -angles.x),
                (float) angles.y, (float) (split ? angles.z : -angles.z));
        // Each strip samples both edges at its midpoint. Limit horizontal error to one
        // model unit as well as limiting strip height, within the existing element budget.
        double apex = ac.dot(x);
        double travel = Math.max(Math.abs(apex), Math.abs(apex - width));
        int rows = rectangle ? 1 : Math.max(2, Math.min(32, (int) Math.ceil(Math.max(height, travel / 2))));
        int index = parent.getCubes().size();
        for (int i = 0; i < rows; i++) {
            // Intersect both edges at the row center. Sample V at the row boundaries.
            float t = rectangle ? 0 : (i + 0.5F) / rows;
            float left = (a.u() + t * (c.u() - a.u())) * texture.getX();
            float right = (b.u() + t * (c.u() - b.u())) * texture.getX();
            float base = (a.v() + b.v()) / 2;
            float bottom = (1 - base - (c.v() - base) * i / rows) * texture.getY();
            float top = (1 - base - (c.v() - base) * (i + 1) / rows) * texture.getY();
            UVMap map = UVMap.fromPerfaceUV(new JsonObject());
            map.getUvMap().put(Direction.NORTH, new Float[]{left, top, right, bottom});
            map.getUvMap().put(Direction.SOUTH, new Float[]{right, top, left, bottom});
            Vec3 position = a.position().add((float) (apex * t), (float) (i * height / rows), 0);
            Vec3 size = new Vec3((float) (width * (1 - t)), (float) (height / rows), 0);
            Cube cube = new Cube(a.position().clone(), position, size, rotation.clone(), false, map);
            cube.setParent(parent.getName());
            while (parent.getCubes().containsKey(index)) index++;
            parent.getCubes().put(index++, cube);
        }
    }
}
