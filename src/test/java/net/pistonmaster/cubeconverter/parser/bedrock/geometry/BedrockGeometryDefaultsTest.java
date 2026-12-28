package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import net.pistonmaster.cubeconverter.model.GeometryQueries;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.GeometryBounds;
import net.pistonmaster.cubeconverter.util.element.Direction;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BedrockGeometryDefaultsTest {
    private static Bone bone() {
        return BedrockGeometryParser.parse("""
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"arm","mirror":true,"inflate":0.25,"cubes":[
                    {"origin":[0,0,0],"size":[4,8,2],"uv":[0,0]},
                    {"origin":[0,0,0],"size":[4,8,2],"uv":[0,0],"mirror":false,"inflate":0}
                  ]}]}]}
                """).get(0).bones().get(0);
    }

    @Test
    void mirrorsBoxUvsUnlessTheCubeOptsOut() {
        final var cubes = bone().getCubes();
        assertArrayEquals(new Float[]{6F, 2F, 2F, 10F}, cubes.get(0).getUvMap().getUvMap().get(Direction.NORTH));
        assertArrayEquals(new Float[]{2F, 2F, 6F, 10F}, cubes.get(1).getUvMap().getUvMap().get(Direction.NORTH));
        assertTrue(cubes.get(0).isMirror());
        assertFalse(cubes.get(1).isMirror());
    }

    @Test
    void inheritsBoneInflationUnlessTheCubeSpecifiesZero() {
        final var cubes = bone().getCubes();
        assertEquals(0.25F, cubes.get(0).getInflate());
        assertEquals(0F, cubes.get(1).getInflate());
    }

    @Test
    void boneBoundsUseTheAuthoredFacesAndRotateTheCubeBeforeIncludingTheBonePivot() {
        var model = BedrockGeometryParser.parse("""
                {"format_version":"1.21.0","minecraft:geometry":[{"bones":[
                  {"name":"panel","cubes":[
                    {"origin":[-3,-4,-5],"size":[6,8,10],"uv":{"west":{"uv":[0,0]}}},
                    {"origin":[-12,-12,-12],"size":[24,24,24],"uv":{}}]},
                  {"name":"turn","pivot":[1,2,3],"rotation":[0,90,0],"cubes":[
                    {"origin":[-3,-4,-5],"size":[6,8,10],"pivot":[0,0,0],"rotation":[0,0,90],"uv":[0,0]}]},
                  {"name":"mirror","mirror":true,"cubes":[
                    {"origin":[-3,-4,-5],"size":[6,8,10],"uv":{"west":{"uv":[0,0],"uv_size":[0,0]}}}]}
                ]}]}
                """).get(0);
        assertEquals(new GeometryBounds(0, -4, -5, 3, 4, 5), GeometryQueries.bounds(model.bones().get(0)));
        var box = GeometryQueries.bounds(model.bones().get(1));
        assertEquals(-5, box.minX(), 1E-5F);
        assertEquals(3, box.maxX(), 1E-5F);
        assertEquals(-1, box.minY(), 1E-5F);
        assertEquals(5, box.maxY(), 1E-5F);
        assertEquals(-8, box.minZ(), 1E-5F);
        assertEquals(2, box.maxZ(), 1E-5F);
        assertEquals(new GeometryBounds(-3, -4, -5, 0, 4, 5), GeometryQueries.bounds(model.bones().get(2)));
    }
}
