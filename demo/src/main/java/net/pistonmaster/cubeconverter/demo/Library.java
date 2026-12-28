package net.pistonmaster.cubeconverter.demo;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonEncoder;
import net.pistonmaster.cubeconverter.resource.EntityLayers;
import net.pistonmaster.cubeconverter.resource.LibraryInput;
import net.pistonmaster.cubeconverter.resource.LibraryResult;
import net.pistonmaster.cubeconverter.resource.ResourceLibrary;

final class Library {
    static final FormatVersion CLIENT = new FormatVersion(1, 26, 70);

    private Library() {}

    private static final JsonEncoder<JsonObject> DOCUMENT = (out, value) -> out.write(value);
    private static final JsonEncoder<LibraryResult.Geometry> GEOMETRY = JsonEncoder.object(
            DOCUMENT.inline(LibraryResult.Geometry::document),
            JsonCodecs.BOOLEAN.defaultField("studio:legacy", LibraryResult.Geometry::inherited, false));
    private static final JsonEncoder<LibraryResult> OUTPUT = JsonEncoder.object(
            DOCUMENT.elements().field("actors", LibraryResult::actors),
            GEOMETRY.map().field("geometry", LibraryResult::geometry),
            DOCUMENT.map().field("clips", LibraryResult::clips),
            DOCUMENT.map().field("controllers", LibraryResult::controllers),
            DOCUMENT.map().field("render_controllers", LibraryResult::renderControllers),
            JsonCodecs.STRING.map().field("versions", LibraryResult::versions));

    static JsonObject resolve(String input) {
        var root = JsonParser.parseString(input).getAsJsonObject();
        var documents = LibraryInput.DECODER.decode(root);
        int[] client = { CLIENT.major(), CLIENT.minor(), CLIENT.patch() };
        var version = root.has("entityVersion") ? EntityLayers.engineVersion(root.get("entityVersion")) : client;
        return OUTPUT.encode(ResourceLibrary.resolve(documents, client, version)).getAsJsonObject();
    }
}
