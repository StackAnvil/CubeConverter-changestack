package net.pistonmaster.cubeconverter.resource;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;
import net.pistonmaster.cubeconverter.resource.PackManifest.Id;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;
import static net.pistonmaster.cubeconverter.codec.JsonField.field;

public final class PackManifestReader {
    private PackManifestReader() {}

    public record Module(String type, Id id, String description, String language, String entry) {}
    public record ScriptDependency(String moduleName, String version) {}
    public record Subpack(String folder, String name, Integer memoryTier) {}
    public record Metadata(List<String> authors, String license, String url, String productType,
                           Map<String, List<String>> generatedWith) {}

    public static final JsonCodec<Subpack> SUBPACK = JsonCodec.object(
            field("folder_name", STRING, Subpack::folder).optional(),
            field("name", STRING, Subpack::name).optional(),
            field("memory_tier", INT, Subpack::memoryTier).optional(),
            Subpack::new);

    public static final JsonCodec<Metadata> METADATA = JsonCodec.object(
            field("authors", STRING.list(), Metadata::authors).defaulted(List.of()),
            field("license", STRING, Metadata::license).optional(),
            field("url", STRING, Metadata::url).optional(),
            field("product_type", STRING, Metadata::productType).optional(),
            field("generated_with", STRING.list().map(), Metadata::generatedWith).defaulted(Map.of()),
            Metadata::new);

    private static final JsonDecoder<Boolean> FLAG = JsonDecoder.of(in -> in.required().getAsBoolean());
    private static final JsonCodec<Integer> PART = INT.validate(value -> value >= 0, "Negative version");
    public static final JsonDecoder<String> VERSION = JsonDecoder.of(input -> {
        if (input.value() instanceof JsonObject version) {
            String result = input.get("major", PART) + "." + input.get("minor", PART) + "." + input.get("patch", PART);
            if (version.has("preRelease")) result += "-" + input.text("preRelease");
            if (version.has("buildMeta")) result += "+" + input.text("buildMeta");
            return result;
        }
        if (input.value() instanceof JsonArray) {
            if (input.array().size() != 3) throw input.expected("three version numbers");
            return versionParts(input);
        }
        return STRING.decode(input);
    });
    private static final JsonCodec<UUID> UUID_VALUE = STRING.xmap(UUID::fromString, UUID::toString);
    private static final JsonDecoder<Id> ID = input -> new Id(input.get("uuid", UUID_VALUE), input.get("version", VERSION));
    private static final JsonDecoder<Module> MODULE = input -> new Module(input.get("type", STRING, null),
            ID.decode(input), input.get("description", STRING, null), input.get("language", STRING, null),
            input.get("entry", STRING, null));
    public static final JsonDecoder<Document> DOCUMENT = input -> new Document(input.object());

    /** A view of the original document. Optional sections are read only when requested. */
    public record Document(JsonObject source) {
        private JsonInput input() { return JsonInput.root(source); }
        private JsonInput headerInput() { return input().field("header"); }
        public PackManifest graph() { return read(source); }
        public int formatVersion() { return input().get("format_version", in -> in.required().getAsInt()); }
        public JsonObject header() { return headerInput().object(); }
        public String name() { return headerInput().text("name"); }
        public String description() { return headerInput().text("description"); }
        public String packScope() { return headerInput().text("pack_scope"); }
        public Boolean allowRandomSeed() { return headerInput().get("allow_random_seed", FLAG, null); }
        public Boolean lockTemplateOptions() { return headerInput().get("lock_template_options", FLAG, null); }
        public String minimumEngineVersion() { return headerInput().get("min_engine_version", ENGINE_VERSION, null); }
        public String baseGameVersion() { return headerInput().get("base_game_version", ENGINE_VERSION, null); }
        public List<String> capabilities() { return input().list("capabilities", STRING); }

        public List<Module> modules() {
            return input().list("modules", MODULE);
        }

        public List<ScriptDependency> scripts() { return dependencies(input(), true, SCRIPT); }
        public List<Subpack> subpacks() { return input().list("subpacks", SUBPACK); }
        public Metadata metadata() { return METADATA.decode(input().objectOrEmpty("metadata")); }
    }

    private static final JsonDecoder<ScriptDependency> SCRIPT = in ->
            new ScriptDependency(in.text("module_name"), in.get("version", VERSION));

    /** Keep script and pack dependencies lazy and report the original array index on failure. */
    private static <T> List<T> dependencies(JsonInput root, boolean scripts, JsonDecoder<T> decoder) {
        return root.list("dependencies", INPUT).stream()
                .filter(in -> in.has("module_name") == scripts).map(decoder::decode).toList();
    }

    public static final JsonDecoder<PackManifest> GRAPH = in ->
            new PackManifest(in.get("header", ID), dependencies(in, false, ID));

    public static PackManifest read(JsonObject manifest) { return GRAPH.decode(manifest); }

    /** Map folder_name to the display name in manifest order. Selection is up to the host. */
    public static Map<String, String> subpacks(JsonObject manifest) {
        var folders = new LinkedHashMap<String, String>();
        for (var subpack : JsonInput.root(manifest).list("subpacks", INPUT)) {
            String folder = subpack.get("folder_name", TEXT);
            folders.put(folder, subpack.get("name", TEXT, folder));
        }
        return Collections.unmodifiableMap(folders);
    }

    private static final JsonDecoder<String> ENGINE_VERSION = VERSION.when(
            value -> !value.isJsonArray(), PackManifestReader::versionParts);

    private static String versionParts(JsonInput input) {
        return PART.list().decode(input).stream().map(String::valueOf).collect(Collectors.joining("."));
    }
}
