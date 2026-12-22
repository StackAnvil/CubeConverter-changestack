package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** A missing member has a null value. An explicit JSON null remains JsonNull. */
public record JsonInput(JsonElement value, String path) {
    public static JsonInput root(JsonElement value) { return new JsonInput(value, "$"); }

    public JsonElement required() {
        if (value == null) throw expected("value");
        return value;
    }

    public JsonElement raw(String name) { return object().get(name); }
    public boolean has(String name) { return object().has(name); }
    public String text(String name) { return get(name, JsonCodecs.TEXT, null); }
    public boolean flag(String name) { return has(name) && raw(name).getAsBoolean(); }

    public <T> List<T> list(String name, JsonDecoder<T> item) { return get(name, item.list(), List.of()); }
    public <T> Map<String, T> members(String name, JsonDecoder<T> item) { return get(name, item.members(), Map.of()); }

    public JsonInput field(String name) {
        return new JsonInput(raw(name), path + "." + name);
    }

    public JsonInput index(int index) {
        return new JsonInput(array().get(index), path + "[" + index + "]");
    }

    public JsonObject object() {
        if (value instanceof JsonObject object) return object;
        throw expected("object");
    }

    public JsonArray array() {
        if (value instanceof JsonArray array) return array;
        throw expected("array");
    }

    public <T> T get(String name, JsonDecoder<T> decoder) {
        return decoder.decode(field(name));
    }

    public <T> T get(String name, JsonDecoder<T> decoder, T fallback) {
        return has(name) ? get(name, decoder) : fallback;
    }

    public <T> T getOrCreate(String name, JsonDecoder<T> decoder, Supplier<T> fallback) {
        return has(name) ? get(name, decoder) : fallback.get();
    }

    public JsonInput objectOrEmpty(String name) {
        var child = field(name);
        return child.value == null ? new JsonInput(new JsonObject(), child.path) : child;
    }

    public CodecException expected(String type) {
        String actual = value == null ? "missing field" : value.isJsonObject() ? "object"
                : value.isJsonArray() ? "array" : value.toString();
        return new CodecException(path, "Expected " + type + ", found " + actual);
    }
}
