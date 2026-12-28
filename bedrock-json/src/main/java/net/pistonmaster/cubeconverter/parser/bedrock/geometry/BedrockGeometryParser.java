package net.pistonmaster.cubeconverter.parser.bedrock.geometry;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.DecodeContext;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.GeometryCodecs;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.model.element.Cube;
import net.pistonmaster.cubeconverter.model.element.ItemDisplayTransform;
import net.pistonmaster.cubeconverter.model.impl.bedrock.BedrockGeometryModel;
import net.pistonmaster.cubeconverter.resource.BedrockCodecs;
import net.pistonmaster.cubeconverter.resource.BedrockNames;
import net.pistonmaster.cubeconverter.resource.PackJson;
import net.pistonmaster.cubeconverter.util.element.UVMap;
import net.pistonmaster.cubeconverter.util.element.Vec2;
import net.pistonmaster.cubeconverter.util.element.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class BedrockGeometryParser {

    public static List<BedrockGeometryModel> parse(String json) {
        return parse(document(json));
    }

    /** Read a geometry catalog before resolving cross-file parents. Some skin packs end the catalog with a comma. */
    public static JsonObject document(String json) {
        String source = json.trim();
        if (source.endsWith("}")) {
            int last = source.length() - 2;
            while (last > 0 && Character.isWhitespace(source.charAt(last))) last--;
            if (last > 0 && source.charAt(last) == ',') source = source.substring(0, last) + "}";
        }
        return PackJson.object(source);
    }

    public static List<BedrockGeometryModel> parse(JsonObject json) {
        return parse(json, name -> null);
    }

    /**
     * The lookup supplies parent documents from other files in a pack. Skip unresolved legacy
     * chains when siblings are available. An entirely unresolved document still fails.
     */
    public static List<BedrockGeometryModel> parse(JsonObject json, Function<String, JsonObject> lookup) {
        var input = new JsonInput(json, "$", DecodeContext.DEFAULT.withVersion(version(json.get("format_version"))));
        if (input.has("minecraft:geometry") && !(input.raw("minecraft:geometry") instanceof JsonArray)) return null;
        var geometries = new ArrayList<>(MODERN.decode(input));

        new LegacyGeometry(json, lookup).resolve(!geometries.isEmpty()).forEach((name, model) ->
                geometries.add(getGeometry(JsonInput.root(model), name, "texturewidth", "textureheight")));

        return geometries;
    }

    private static FormatVersion version(JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) return null;
        try {
            return FormatVersion.parse(value.getAsString());
        } catch (IllegalArgumentException ignored) {
            return null; // Unversioned packs and nonstandard labels use the modern writer defaults.
        }
    }

    private static final JsonDecoder<Map<String, ItemDisplayTransform>> TRANSFORMS = in -> {
        if (!(in.value() instanceof JsonObject values)) return Map.of();
        var result = new LinkedHashMap<String, ItemDisplayTransform>();
        for (String key : values.keySet()) {
            if (values.get(key).isJsonObject()) result.put(key, ItemDisplayTransform.fromBedrock(key, in.field(key)));
        }
        return result;
    };

    private static final JsonDecoder<List<BedrockGeometryModel>> MODERN = JsonDecoder.object(in -> {
        var geometry = getGeometry(in, "minecraft:geometry", "texture_width", "texture_height");
        geometry.itemDisplayTransforms().putAll(in.get("item_display_transforms", TRANSFORMS, Map.of()));
        return geometry;
    }).listWhere(JsonElement::isJsonObject).defaulted("minecraft:geometry", List.of());

    // Older geometry (format 1.8.0) stores some bone orientations only as bind_pose_rotation. Bedrock
    // applies it to the bone's own cubes about the bone pivot, and child bones keep their authored
    // model-space orientation. Native animations place it beneath their channels: the v1.8 llama body
    // sets bind_pose_rotation [90, 0, 0] and its setup animation resets the body with "-this", while
    // the v1.0 body without a bind pose uses "90 - this". The llama legs are children of that body and
    // hang straight down, so the bind pose must not rotate them. Without the bind pose, the villager
    // and zombie villager hat brims stand upright. Format 1.8.0 has no cube rotation, so a bind pose
    // only meets unrotated cubes; a cube's own rotation keeps precedence.
    private static JsonArray bindPoseRotation(final JsonObject bone) {
        if (bone.get("rotation") instanceof JsonArray) {
            return null;
        }
        return bone.get("bind_pose_rotation") instanceof JsonArray rotation ? rotation : null;
    }

    private static BedrockGeometryModel getGeometry(JsonInput root, String name, String width, String height) {
        var description = root.has("description") ? root.field("description") : root;
        String id = description.get("identifier", JsonCodecs.TEXT, name);
        var model = new BedrockGeometryModel(id, new Vec2(description.get(width, BedrockCodecs.TEXTURE_DIMENSION, BedrockCodecs.DEFAULT_TEXTURE_SIZE),
                description.get(height, BedrockCodecs.TEXTURE_DIMENSION, BedrockCodecs.DEFAULT_TEXTURE_SIZE)), root.context().formatVersion());
        for (String field : LegacyGeometry.VISIBLE_BOUNDS) {
            if (description.has(field)) model.visibleBounds().add(field, description.raw(field).deepCopy());
        }
        if (root.has("cape")) model.cape(root.text("cape"));
        var bones = new LinkedHashMap<String, JsonInput>();
        var repeated = new HashMap<String, List<JsonObject>>();
        var input = new JsonInput(root.value(), id, root.context());
        for (var entry : input.list("bones", in -> in)) {
            String key = BedrockNames.lowercase(entry.get("name", JsonCodecs.TEXT));
            if (bones.putIfAbsent(key, entry) != null)
                repeated.computeIfAbsent(key, ignored -> new ArrayList<>()).add(entry.object());
        }
        repeated.forEach((key, more) -> bones.put(key, mergeBone(bones.get(key), more)));
        for (var entry : bones.entrySet()) {
            var bone = BONE.decode(entry.getValue());
            if (!bone.getParent().isEmpty()) {
                var parent = bones.get(BedrockNames.lowercase(bone.getParent()));
                if (parent != null) bone.setParent(parent.get("name", JsonCodecs.TEXT));
            }
            // Repeated declarations and the legacy pufferfish root can refer to themselves.
            if (bone.getName().equals(bone.getParent())
                    && (name.startsWith("geometry.") || repeated.containsKey(entry.getKey())))
                bone.setParent("");
            model.bones().add(bone);
        }
        return model;
    }

    private static JsonInput mergeBone(JsonInput first, List<JsonObject> more) {
        var bone = first.object().deepCopy();
        // A nonzero update replaces inflation on earlier cubes. The cubes in its own
        // declaration inherit it only if they lack an explicit value. A later zero
        // leaves both ranges intact, so apply the last nonzero update just once.
        var inflation = bone.get("inflate");
        int earlier = 0;
        int inherited = cubeCount(bone);
        for (var next : more) {
            int before = cubeCount(bone);
            appendFields(bone, next);
            if (bone.has("inflate") && bone.get("inflate").getAsFloat() != 0) {
                inflation = bone.get("inflate");
                earlier = before;
                inherited = cubeCount(bone);
            }
        }
        if (inflation != null && inflation.getAsFloat() != 0) {
            var cubes = bone.getAsJsonArray("cubes");
            for (int i = 0; i < inherited; i++) {
                var cube = cubes.get(i).getAsJsonObject();
                if (i < earlier || !cube.has("inflate")) cube.add("inflate", inflation);
            }
        }
        return first.withValue(bone);
    }

    private static int cubeCount(JsonObject bone) {
        return bone.get("cubes") instanceof JsonArray cubes ? cubes.size() : 0;
    }

    private static void appendFields(JsonObject bone, JsonObject next) {
        for (var field : next.entrySet()) {
            String key = field.getKey();
            var value = field.getValue();
            if (key.equals("cubes") && bone.get(key) instanceof JsonArray cubes && value instanceof JsonArray more) {
                cubes.addAll(more.deepCopy());
            } else if (key.equals("locators") && bone.get(key) instanceof JsonObject locators
                    && value instanceof JsonObject points) {
                for (var point : points.entrySet()) {
                    if (!locators.has(point.getKey())) locators.add(point.getKey(), point.getValue());
                }
            } else {
                bone.add(key, value.deepCopy());
            }
        }
    }

    private static final JsonDecoder<Bone> BONE = in -> {
        var pivot = vector(in, "pivot");
        var rotation = in.raw("rotation") instanceof JsonArray ? vector(in, "rotation") : Vec3.zero();
        var bone = new Bone(in.get("name", JsonCodecs.TEXT), pivot, rotation);
        bone.getGeometry().read(in.object());
        if (in.has("parent") && !in.raw("parent").isJsonNull()) bone.setParent(in.text("parent"));
        if (in.has("cubes")) {
            var defaults = new CubeDefaults(bone, bindPoseRotation(in.object()), in);
            for (var cube : in.list("cubes", defaults)) bone.getCubes().put(bone.getCubes().size(), cube);
        }
        return bone;
    };

    private static Vec3 vector(JsonInput in, String key) {
        return in.getOrCreate(key, GeometryCodecs.VEC3, Vec3::zero);
    }

    private record CubeDefaults(Bone bone, JsonArray bindPose, JsonInput parent) implements JsonDecoder<Cube> {
        @Override
        public Cube decode(JsonInput in) {
            var position = vector(in, "origin");
            var size = vector(in, "size");
            boolean bound = bindPose != null && !(in.raw("rotation") instanceof JsonArray);
            var rotation = bound ? new Vec3(bindPose) : vector(in, "rotation");
            // A local rotation without an explicit pivot turns around the uninflated cube center.
            Vec3 pivot;
            if (bound) pivot = bone.getPivot().clone();
            else if (in.has("rotation") && !in.has("pivot")) {
                pivot = new Vec3(position.getX() + size.getX() / 2F, position.getY() + size.getY() / 2F,
                        position.getZ() + size.getZ() / 2F);
            } else pivot = vector(in, "pivot");
            boolean mirrored = in.inherited("mirror", v -> v.value().getAsBoolean(), parent, false);
            UVMap map;
            // An omitted UV keeps the default box origin. An empty object hides all six faces.
            if (!in.has("uv") || in.raw("uv") instanceof JsonArray) {
                var uv = in.getOrCreate("uv", GeometryCodecs.VEC2, () -> new Vec2(0, 0));
                map = UVMap.fromBoxUV(size, new Float[]{uv.getX(), uv.getY()}, mirrored);
            } else map = UVMap.perFace(size).decode(in);
            var cube = new Cube(pivot, position, size, rotation, mirrored, map);
            cube.setParent(bone.getName());
            cube.setInflate(in.inherited("inflate", v -> v.value().getAsFloat(), parent, 0F));
            return cube;
        }
    }
}
