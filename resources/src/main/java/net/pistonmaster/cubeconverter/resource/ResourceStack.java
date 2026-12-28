package net.pistonmaster.cubeconverter.resource;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/** Resolve file overrides before indexing the definitions inside each file. */
public final class ResourceStack {
    private ResourceStack() {}

    public interface Pack<T> {
        PackManifest manifest();
        Map<String, T> files();
    }

    public record File<T>(PackManifest.Id pack, String path, T value) {}

    public static <T> List<File<T>> visible(List<? extends Pack<T>> packs) {
        return visible(packs, UnaryOperator.identity());
    }

    static <T> List<File<T>> visible(List<? extends Pack<T>> packs, UnaryOperator<T> prepare) {
        var order = PackManifest.order(packs.stream().map(Pack::manifest).toList());
        var byId = new HashMap<PackManifest.Id, Pack<T>>();
        for (var pack : packs) byId.put(pack.manifest().id(), pack);
        var visible = new LinkedHashMap<String, File<T>>();
        for (var id : order) {
            for (var entry : new TreeMap<>(byId.get(id).files()).entrySet()) {
                T value = prepare.apply(entry.getValue());
                if (value == null && entry.getValue() != null) continue;
                String path = entry.getKey();
                visible.remove(path);
                visible.put(path, new File<>(id, path, value));
            }
        }
        return List.copyOf(visible.values());
    }
}
