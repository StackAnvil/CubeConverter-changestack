package net.pistonmaster.cubeconverter.demo;

import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ActorRenderContext;
import net.pistonmaster.cubeconverter.data.bedrock.controller.BedrockRenderController;
import net.pistonmaster.cubeconverter.data.bedrock.controller.ModelBindings;
import net.pistonmaster.cubeconverter.data.bedrock.controller.RenderEvaluation;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.resource.ActorMaterials;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class Surfaces {
    record Layer(String geometry, List<String> textures, Map<String, String> materials, List<String> hidden,
                 boolean unlit, float light, float[] uv, Map<String, RenderEvaluation.Tint> colors) {}

    private final Map<String, BedrockRenderController> definitions = Actor.renderControllers();
    private final BedrockActorData entity;
    private final Viewer viewer;
    private final Scope scope;
    private final ActorMaterials materials = new ActorMaterials();
    private final RenderEvaluation.Timing timing;

    Surfaces(Viewer viewer, Scope scope, BedrockActorData entity, Actor.Resources resources) {
        this.viewer = viewer;
        this.scope = scope;
        this.entity = entity;
        bind("texture", entity.resources().textures());
        bind("material", entity.resources().materials());
        for (var controller : resources.render())
            definitions.put(controller.identifier(), controller);
        resources.materials().forEach(materials::add);
        timing = ActorRenderContext.timing(entity, definitions);
    }

    private void bind(String name, Map<String, ?> values) {
        var binding = new MutableObjectBinding();
        values.forEach((key, value) -> binding.set(key, Value.of(value)));
        scope.set(name, binding);
    }

    void bindGeometry() {
        var binding = new MutableObjectBinding();
        entity.resources().geometries().forEach((alias, id) ->
                binding.set(alias, Value.of(viewer.modelName(id))));
        scope.set("geometry", binding);
    }

    Map<String, List<String>> bindings() {
        var result = new HashMap<String, List<String>>();
        for (var pair : ModelBindings.collect(entity, definitions::get)) {
            String id = entity.resources().geometries().get(pair.geometry());
            String path = entity.resources().textures().get(pair.texture());
            if (id != null && path != null) result.computeIfAbsent(viewer.modelName(id), k -> new ArrayList<>()).add(path);
        }
        return result;
    }

    BedrockActorData entity() { return entity; }

    boolean available() {
        return entity.controllers().stream().anyMatch(ref -> definitions.containsKey(ref.identifier()));
    }

    ActorMaterials.Effective effective(String id) {
        return materials.resolve(id);
    }

    Map<Integer, ActorMaterials.Sampler> samplers(String id) {
        return materials.samplers(id);
    }

    List<Layer> evaluate(Runnable animate) {
        var result = new ArrayList<Layer>();
        for (var layer : RenderEvaluation.layers(entity, definitions, viewer::name,
                arrays -> bind("array", arrays), viewer::number,
                viewer::boneOrder, timing, animate)) {
            var surface = layer.surface();
            String geometry = surface.selection().geometry();
            var bones = viewer.boneOrder(geometry).visibility();
            var hidden = bones.stream().filter(name -> !layer.visible(name, true)).toList();
            result.add(new Layer(geometry, surface.textures(), surface.selection().materials(), hidden, layer.controller().ignoreLighting(),
                    surface.light(), new float[]{surface.offsetU(), surface.offsetV(), surface.scaleU(), surface.scaleV()},
                    layer.colors()));
        }
        return result;
    }
}
