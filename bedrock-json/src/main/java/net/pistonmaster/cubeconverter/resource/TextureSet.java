package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.STRING;

/** Authored texture channels. Four-channel uniforms use RGBA order for both hex strings and arrays. */
public record TextureSet(Channel color, Channel normal, Channel heightmap, Channel metalnessEmissiveRoughness,
                         Channel metalnessEmissiveRoughnessSubsurface) {
    public sealed interface Channel permits Image, Uniform {}
    public record Image(String name) implements Channel {}
    public record Uniform(List<Integer> channels) implements Channel {
        public Uniform { channels = List.copyOf(channels); }
    }

    private static final String MER = "metalness_emissive_roughness";
    private static final String MERS = "metalness_emissive_roughness_subsurface";
    private static final Set<String> LAYERS = Set.of("color", "normal", "heightmap", MER, MERS);
    private static final JsonDecoder<Integer> BYTE = in -> {
        if (!(in.required() instanceof JsonPrimitive value)) throw in.expected("channel value");
        if (value.isBoolean()) return value.getAsBoolean() ? 1 : 0;
        if (!value.isNumber()) throw in.expected("numeric channel");
        // Bedrock defaults floating-point tokens to 255, including whole values written as 20.0.
        String token = value.getAsString();
        if (token.indexOf('.') >= 0 || token.indexOf('e') >= 0 || token.indexOf('E') >= 0) return 255;
        return Math.max(0, Math.min(255, (int) value.getAsDouble()));
    };

    private static JsonDecoder<Channel> channel(int size) {
        return in -> {
            if (in.required() instanceof JsonPrimitive p && p.isString()) {
                String text = STRING.decode(in);
                if (!text.startsWith("#")) return new Image(text);
                if (size == 0 || text.length() != 1 + 2 * size || !text.substring(1).matches("[a-fA-F0-9]+"))
                    throw in.expected(size + " hexadecimal channels");
                var channels = new ArrayList<Integer>(size);
                for (int i = 1; i < text.length(); i += 2)
                    channels.add(Integer.parseInt(text.substring(i, i + 2), 16));
                // The fourth component comes first in eight-digit hexadecimal values.
                if (size == 4) channels.add(channels.remove(0));
                return new Uniform(channels);
            }
            if (size == 0) throw in.expected("image name");
            return new Uniform(BYTE.listOfSize(size).decode(in));
        };
    }

    public static final JsonDecoder<TextureSet> DECODER = root -> {
        String version = root.get("format_version", STRING);
        if (!version.equals("1.16.100") && !version.equals("1.21.30"))
            throw root.field("format_version").expected("1.16.100 or 1.21.30");
        for (String name : root.object().keySet()) {
            if (!name.equals("format_version") && !name.equals("minecraft:texture_set"))
                throw root.field(name).expected("texture set field");
        }
        JsonInput in = root.field("minecraft:texture_set");
        for (String layer : in.object().keySet()) {
            if (!LAYERS.contains(layer) || layer.equals(MERS) && version.equals("1.16.100"))
                throw in.field(layer).expected("supported texture layer for " + version);
        }
        if (in.has("normal") && in.has("heightmap")) throw in.expected("either normal or heightmap");
        if (in.has(MER) && in.has(MERS)) throw in.expected("either " + MER + " or " + MERS);
        return new TextureSet(in.get("color", channel(4)), in.get("normal", channel(0), null),
                in.get("heightmap", channel(0), null), in.get(MER, channel(3), null), in.get(MERS, channel(4), null));
    };

    public static TextureSet read(JsonObject document) { return DECODER.decode(document); }

    /** Referenced images belong to the same pack and directory as the definition. */
    public record Resolved(TextureSet definition, PackResources.Layer layer, String path) {
        public Resolved {
            if (definition.color instanceof Image image && layer.files().resolveTexture(imagePath(path, image)) == null)
                throw new IllegalArgumentException("Missing local texture " + image.name());
        }

        public PackResources.Texture texture(Image image) {
            String file = layer.files().resolveTexture(imagePath(image));
            return file == null ? null : new PackResources.Texture(layer, file);
        }

        public String imagePath(Image image) {
            return imagePath(path, image);
        }

        private static String imagePath(String path, Image image) {
            String directory = path.substring(0, path.lastIndexOf('/') + 1);
            String relative = image.name().replace('\\', '/');
            if (relative.endsWith("/")) relative = relative.substring(0, relative.length() - 1);
            String name = PackLayout.normalize(directory + relative);
            // Do not let directory-backed packs resolve dot segments that are literal in archives.
            if (name.endsWith("/") || name.contains("/./") || name.contains("/../")
                    || name.endsWith("/.") || name.endsWith("/.."))
                throw new IllegalArgumentException("Invalid relative texture " + image.name());
            return name;
        }
    }
}
