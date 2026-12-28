package net.pistonmaster.cubeconverter.resource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Authored defaults for the client pack-setting queries, before any player overrides. */
public final class PackSettings {
    private final Map<String, PackManifestReader.Setting> settings = new HashMap<>();

    /** Supply settings in pack order, from the bottom of the stack to the top. */
    public PackSettings(List<PackManifestReader.Setting> declarations) {
        for (var entry : declarations) {
            if (entry instanceof PackManifestReader.Toggle toggle) settings.put(toggle.name(), toggle);
            else if (entry instanceof PackManifestReader.Slider slider) settings.put(slider.name(), slider);
            else if (entry instanceof PackManifestReader.Dropdown dropdown) settings.put(dropdown.name(), dropdown);
            else if (entry instanceof PackManifestReader.MultiSelect multi) settings.put(multi.name(), multi);
        }
    }

    public float slider(String name) {
        return settings.get(name) instanceof PackManifestReader.Slider slider ? slider.defaultValue() : 0F;
    }

    public boolean enabled(String name) {
        return settings.get(name) instanceof PackManifestReader.Toggle toggle && toggle.defaultValue();
    }

    public boolean selected(String name, String option) {
        var entry = settings.get(name);
        if (entry instanceof PackManifestReader.Dropdown dropdown) return dropdown.defaultValue().equals(option);
        return entry instanceof PackManifestReader.MultiSelect multi && multi.defaults().contains(option);
    }
}
