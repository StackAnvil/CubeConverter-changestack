package net.pistonmaster.cubeconverter.animation;

import com.google.gson.JsonObject;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Resolve legacy direct controllers and modern weighted animation aliases in playback order. */
public record ActorScripts(Map<String, String> aliases, List<Root> roots, BedrockActorData.Scripts scripts,
                           boolean explicitScale) {
    public record Root(String name, String weight, boolean direct) {}

    public ActorScripts {
        aliases = BedrockNames.index(aliases);
        roots = List.copyOf(roots);
    }

    public static ActorScripts read(JsonObject description, Map<String, String> overrides) {
        var aliases = new LinkedHashMap<String, String>();
        if (description.has("animations")) {
            var definitions = description.getAsJsonObject("animations");
            for (String name : BedrockNames.dictionaryKeys(definitions.keySet()).values())
                aliases.put(name, definitions.get(name).getAsString());
        }
        aliases.putAll(BedrockNames.dictionary(overrides));
        var roots = new ArrayList<Root>();
        for (var controller : BedrockActorData.AnimationController.parse(description.getAsJsonArray("animation_controllers")))
            roots.add(new Root(controller.identifier(), "", true));
        var scriptsField = description.get("scripts");
        var authored = scriptsField == null || scriptsField.isJsonNull() ? null : scriptsField.getAsJsonObject();
        var scripts = authored == null ? BedrockActorData.Scripts.EMPTY : BedrockActorData.Scripts.parse(authored);
        for (var animation : scripts.animates())
            roots.add(new Root(animation.name(), animation.expression(), false));
        return new ActorScripts(aliases, roots, scripts, authored != null && authored.has("scale"));
    }
}
