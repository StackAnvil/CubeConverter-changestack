package net.pistonmaster.cubeconverter.codec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

@FunctionalInterface
public interface JsonDecoder<T> extends Decoder<JsonInput, T> {
    default T decode(JsonElement value) {
        return decode(value, "$");
    }

    default T decode(JsonElement value, String source) {
        return decode(new JsonInput(value, source));
    }

    default JsonDecoder<List<T>> list() {
        return in -> {
            int size = in.array().size();
            var values = new ArrayList<T>(size);
            for (int i = 0; i < size; i++) values.add(decode(in.index(i)));
            return List.copyOf(values);
        };
    }

    default JsonDecoder<List<T>> singleOrList() {
        var many = list();
        return in -> in.value() instanceof JsonArray ? many.decode(in) : List.of(decode(in));
    }

    default JsonDecoder<T> when(Predicate<JsonElement> matches, JsonDecoder<T> otherwise) {
        return in -> (matches.test(in.value()) ? this : otherwise).decode(in);
    }

    default JsonDecoder<Map<String, T>> members() {
        return members(key -> true);
    }

    default JsonDecoder<Map<String, T>> members(Predicate<String> include) {
        return in -> {
            var values = new LinkedHashMap<String, T>();
            for (String key : in.object().keySet()) if (include.test(key)) values.put(key, in.get(key, this));
            return Collections.unmodifiableMap(values);
        };
    }

    /** Decode entries in source order without collapsing distinct spellings of the same key. */
    default <U> JsonDecoder<List<U>> entries(BiFunction<String, T, U> entry) {
        return entries(value -> true, entry);
    }

    default <U> JsonDecoder<List<U>> entries(Predicate<JsonElement> include, BiFunction<String, T, U> entry) {
        return of(in -> {
            var result = new ArrayList<U>();
            for (String key : in.object().keySet()) {
                var child = in.field(key);
                if (!include.test(child.value())) continue;
                result.add(at(child, input -> entry.apply(key, decode(input))));
            }
            return List.copyOf(result);
        });
    }

    static <T> JsonDecoder<List<T>> flatten(JsonDecoder<List<T>> group) {
        return in -> {
            var values = new ArrayList<T>();
            int size = in.array().size();
            for (int i = 0; i < size; i++) values.addAll(group.decode(in.index(i)));
            return List.copyOf(values);
        };
    }

    /** Decode recognized component names in declaration order. Unknown components belong to other readers. */
    static <T> JsonDecoder<List<T>> variants(Map<String, ? extends JsonDecoder<? extends T>> cases) {
        var variants = Map.copyOf(cases);
        return in -> {
            var values = new ArrayList<T>();
            for (String key : in.object().keySet()) {
                var decoder = variants.get(key);
                if (decoder != null) values.add(in.get(key, decoder));
            }
            return List.copyOf(values);
        };
    }

    static <T> JsonDecoder<T> dispatch(String tag, Map<String, ? extends JsonDecoder<? extends T>> cases) {
        var variants = Map.copyOf(cases);
        return in -> {
            var key = in.field(tag);
            var decoder = variants.get(JsonCodecs.STRING.decode(key));
            if (decoder == null) throw key.expected("known " + tag);
            return decoder.decode(in);
        };
    }

    /** Validate the object even when the constructor reads only optional fields. */
    static <T> JsonDecoder<T> object(Function<JsonInput, T> constructor) {
        return of(in -> {
            in.object();
            return constructor.apply(in);
        });
    }

    static <T> JsonDecoder<T> of(Function<JsonInput, T> read) {
        return input -> at(input, read);
    }

    private static <T> T at(JsonInput input, Function<JsonInput, T> read) {
        try {
            return read.apply(input);
        } catch (CodecException failure) {
            throw failure;
        } catch (IllegalArgumentException | IllegalStateException | UnsupportedOperationException | ArithmeticException failure) {
            throw new CodecException(input.path(), failure);
        }
    }
}
