package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.animation.Molang;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.render.RenderArrays;
import net.pistonmaster.cubeconverter.render.SurfaceRules;
import net.pistonmaster.cubeconverter.resource.BoneMaterials;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/** Evaluate resource names and numeric rules in the host's current actor scope. */
public final class RenderEvaluation {
    private RenderEvaluation() {}

    @FunctionalInterface
    public interface Names<E extends Exception> {
        String evaluate(String source) throws E;
    }

    public record Selection(String geometry, Map<String, String> materials) {}
    /** Resolved entries identify one exact bone. Authored patterns match case-insensitively. */
    public record Visibility(String pattern, boolean visible, boolean resolved) {
        public Visibility(String pattern, boolean visible) { this(pattern, visible, false); }

        private boolean matches(String bone) {
            return resolved ? pattern.equals(bone) : BoneMaterials.matches(pattern, bone);
        }
    }

    public record Surface(Selection selection, List<String> textures, List<Visibility> visibility,
                          float offsetU, float offsetV, float scaleU, float scaleV, float light) {
        private boolean drawable() {
            return !selection.geometry().isBlank() && !textures.isEmpty() && !textures.get(0).isBlank();
        }
    }

    static <E extends Exception> Map<String, String[]> arrays(List<BedrockRenderController.Array> group,
                                                              Names<E> names, String resource) throws E {
        if (group.isEmpty()) return Map.of();
        if (resource == null) {
            // Callback-only hosts can supply their own expressions and nested array definitions.
            var definitions = new LinkedHashMap<String, List<String>>();
            for (var array : group) definitions.put(RenderArrays.key(array.name()), array.values());
            return RenderArrays.resolve(definitions, names::evaluate);
        }
        // An actor array stores one resource slot per entry. Only the index is a MoLang program.
        var result = new LinkedHashMap<String, String[]>();
        for (var array : group) {
            var values = new String[array.values().size()];
            for (int i = 0; i < values.length; i++) {
                String alias = resourceAlias(array.values().get(i), resource);
                values[i] = alias == null ? "" : names.evaluate(alias);
            }
            result.put(RenderArrays.key(array.name()), values);
        }
        return result;
    }

    private static String resourceAlias(String source, String prefix) {
        int start = 0, end = source.length();
        while (true) {
            while (start < end && Character.isWhitespace(source.charAt(start))) start++;
            while (start < end && Character.isWhitespace(source.charAt(end - 1))) end--;
            if (end - start < 2 || source.charAt(start) != '(' || source.charAt(end - 1) != ')') break;
            start++;
            end--;
        }
        if (end - start <= prefix.length() || !source.regionMatches(true, start, prefix, 0, prefix.length()))
            return null;
        for (int i = start + prefix.length(); i < end; i++) {
            char c = source.charAt(i);
            if (c != '_' && !Character.isLetterOrDigit(c)) return null;
        }
        return source.substring(start, end);
    }

    /** Replace the array binding for each resource type. Leave textures bound for {@link #textures}. */
    public static <E extends Exception> Selection select(BedrockRenderController controller, Names<E> names,
                                                         Consumer<Map<String, String[]>> bind) throws E {
        var pass = prepare(controller, names, bind, DEFERRED, null);
        var selection = pass.select(names, bind, List.of(), List.of());
        bind.accept(pass.textureArrays);
        return selection;
    }

    public static final Timing DEFERRED = new Timing(true, Set.of(), Map.of());

    /** Actor-wide texture timing, skipped base colors and equivalent expressions for material batching. */
    public record Timing(boolean deferredTextures, Set<String> skippedBaseColors, Map<String, String> groupKeys) {
        public Timing {
            skippedBaseColors = Set.copyOf(skippedBaseColors);
            groupKeys = Map.copyOf(groupKeys);
        }

        private String key(String source) { return groupKeys.getOrDefault(source, source); }
    }

    private record MaterialGroup(List<String> expressions) {}
    private record Shading(float light, SurfaceRules.Coordinates coordinates, Map<String, Tint> colors) {}

    private record Pass(BedrockRenderController controller, String geometry, Map<String, String[]> textureArrays,
                        Map<String, String[]> materialArrays, List<String> earlyTextures, RenderBoneOrder bones, Timing timing) {
        <E extends Exception> Selection select(Names<E> names, Consumer<Map<String, String[]>> bind,
                List<Pass> passes, List<Visibility> visibility) throws E {
            bind.accept(materialArrays);
            if (bones != null) return new Selection(geometry, resolvedMaterials(names, passes, visibility));
            var materials = new LinkedHashMap<String, String>();
            for (var assignment : controller.materialAssignments()) {
                // Callback hosts apply the patterns later. Preserve the final declaration's priority.
                materials.remove(assignment.pattern());
                materials.put(assignment.pattern(), names.evaluate(assignment.expression()));
            }
            return new Selection(geometry, Collections.unmodifiableMap(materials));
        }

        private <E extends Exception> Map<String, String> resolvedMaterials(Names<E> names, List<Pass> passes,
                List<Visibility> visibility) throws E {
            // The client batches by material and visibility expressions across draws of one geometry.
            // Each draw runs its material once per visible group, at the group's first visible bone.
            var hidden = new HashSet<String>();
            if (earlyTextures == null)
                for (var part : visibility) if (!part.visible()) hidden.add(part.pattern());
            var selected = new HashMap<String, MaterialGroup>();
            var values = new HashMap<MaterialGroup, String>();
            for (String bone : bones.materials()) {
                var rule = lastMatch(bone, controller.materialAssignments(), BedrockRenderController.MaterialAssignment::pattern);
                if (rule == null) continue;
                var terms = new ArrayList<String>(passes.size() * 2);
                for (var pass : passes) {
                    if (!geometry.equals(pass.geometry)) continue;
                    var material = pass == this ? rule : lastMatch(bone, pass.controller.materialAssignments(),
                            BedrockRenderController.MaterialAssignment::pattern);
                    var part = lastMatch(bone, pass.controller.partVisibility(), BedrockRenderController.BoneVisibility::pattern);
                    terms.add(material == null ? null : timing.key(material.expression()));
                    terms.add(part == null ? null : timing.key(part.expression()));
                }
                var group = new MaterialGroup(terms);
                selected.put(bone, group);
                if (!hidden.contains(bone) && !values.containsKey(group))
                    values.put(group, names.evaluate(rule.expression()));
            }
            var materials = new LinkedHashMap<String, String>();
            for (String bone : bones.visibility()) materials.put(bone, values.getOrDefault(selected.get(bone), ""));
            return Collections.unmodifiableMap(materials);
        }

        <E extends Exception> float light(Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers) throws E {
            bind.accept(textureArrays);
            return numbers.evaluate(controller.lightColorMultiplierExpression());
        }

        <E extends Exception> Shading shade(Molang.Numbers<E> numbers, float light,
                Condition<E> condition) throws E {
            var coords = SurfaceRules.coordinates(controller.uvAnimation(), numbers);
            if (controller.colors().isEmpty()) return new Shading(light, coords, Map.of());
            var colors = new LinkedHashMap<String, Tint>();
            for (var entry : controller.colors().entrySet()) {
                if (entry.getKey().equals("color") || bones != null && !active(entry.getKey(), condition)) continue;
                colors.put(entry.getKey(), tint(entry.getValue(), numbers));
            }
            var base = controller.colors().get("color");
            if (base != null && !timing.skippedBaseColors().contains(controller.identifier())) {
                // With deferred selection the client runs two complete RGBA samples after the overlay.
                // Both can write variables that the next texture expression reads.
                if (bones != null && earlyTextures == null) tint(base, numbers);
                colors.put("color", tint(base, numbers));
            }
            return new Shading(light, coords, Map.copyOf(colors));
        }

        <E extends Exception> Surface finish(Names<E> names, Consumer<Map<String, String[]>> bind,
                Shading shading, Condition<E> condition, List<Pass> passes) throws E {
            var images = earlyTextures == null ? textures(controller, names) : earlyTextures;
            var visible = visibility(condition);
            var selection = select(names, bind, passes, visible);
            if (!materialArrays.isEmpty() || !textureArrays.isEmpty()) bind.accept(textureArrays);
            var coords = shading.coordinates();
            return new Surface(selection, images, visible, coords.offsetU(), coords.offsetV(),
                    coords.scaleU(), coords.scaleV(), shading.light());
        }

        private static <E extends Exception> Tint tint(BedrockRenderController.Color color,
                Molang.Numbers<E> numbers) throws E {
            return new Tint(channel(color.red(), numbers), channel(color.green(), numbers),
                    channel(color.blue(), numbers), channel(color.alpha(), numbers));
        }

        private <E extends Exception> boolean active(String color, Condition<E> condition) throws E {
            return switch (color) {
                case "on_fire_color" -> condition.test("q.is_on_fire");
                case "is_hurt_color" -> condition.test("q.is_hurt");
                case "hurt_color" -> !controller.colors().containsKey("is_hurt_color") && condition.test("q.is_hurt");
                default -> true;
            };
        }

        private <E extends Exception> List<Visibility> visibility(Condition<E> condition) throws E {
            if (controller.partVisibility().isEmpty()) return List.of();
            if (bones == null || earlyTextures != null) {
                return SurfaceRules.visibility(controller.partVisibility(), condition::test, Visibility::new);
            }
            // In the deferred path, a wildcard can produce a different value for each bone.
            var result = new ArrayList<Visibility>();
            for (String bone : bones.visibility()) {
                var rule = lastMatch(bone, controller.partVisibility(), BedrockRenderController.BoneVisibility::pattern);
                if (rule != null) result.add(new Visibility(bone, condition.test(rule.expression()), true));
            }
            return List.copyOf(result);
        }
    }

    private static <T> T lastMatch(String bone, List<T> rules, Function<T, String> pattern) {
        for (int i = rules.size() - 1; i >= 0; i--) {
            T rule = rules.get(i);
            if (BoneMaterials.matches(pattern.apply(rule), bone)) return rule;
        }
        return null;
    }

    private static <E extends Exception> Pass prepare(BedrockRenderController controller, Names<E> names,
            Consumer<Map<String, String[]>> bind, Timing timing, Function<String, RenderBoneOrder> bones) throws E {
        // Resolve all references before publishing any group so a cycle cannot leave a partial binding.
        var geometries = arrays(controller.geometries(), names, bones == null ? null : "geometry.");
        var textures = arrays(controller.textures(), names, bones == null ? null : "texture.");
        var materials = arrays(controller.materials(), names, bones == null ? null : "material.");
        bind.accept(geometries);
        String geometry = names.evaluate(controller.geometryExpression());
        boolean early = !timing.deferredTextures();
        if (early) bind.accept(textures);
        return new Pass(controller, geometry, textures, materials, early ? textures(controller, names) : null,
                bones == null ? null : bones.apply(geometry), timing);
    }

    public static <E extends Exception> List<String> textures(BedrockRenderController controller, Names<E> names) throws E {
        var result = new ArrayList<String>();
        for (var expression : controller.textureExpressions()) result.add(names.evaluate(expression));
        return List.copyOf(result);
    }

    public static <E extends Exception> Surface evaluate(BedrockRenderController controller, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers) throws E {
        return evaluate(controller, names, bind, numbers, controller.uvAnimation(),
                expression -> numbers.evaluate(expression) != 0);
    }

    @FunctionalInterface
    public interface Condition<E extends Exception> {
        boolean test(String expression) throws E;
    }

    public static <E extends Exception> Surface evaluate(BedrockRenderController controller, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers,
            BedrockRenderController.UvAnimation uv, Condition<E> condition) throws E {
        var pass = prepare(controller, names, bind, DEFERRED, null);
        var shading = new Shading(pass.light(bind, numbers),
                SurfaceRules.coordinates(uv, numbers), Map.of());
        return pass.finish(names, bind, shading, condition, List.of());
    }

    public record Tint(Float red, Float green, Float blue, Float alpha) {}

    public record Layer(BedrockRenderController controller, Surface surface, Map<String, Tint> colors) {
        public boolean visible(String bone, boolean initial) {
            for (var rule : surface.visibility())
                if (rule.matches(bone)) initial = rule.visible();
            return initial;
        }
    }

    /** Evaluate active references in declaration order, rebinding arrays for each draw. */
    public static <E extends Exception> List<Layer> layers(BedrockActorData entity,
            Map<String, BedrockRenderController> controllers, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers) throws E {
        // Callback hosts can use a material or tint to enable a later draw. Finish each one in order.
        var result = new ArrayList<Layer>();
        for (var reference : entity.controllers()) {
            if (!reference.condition().isBlank() && numbers.evaluate(reference.condition()) == 0) continue;
            var controller = controllers.get(reference.identifier());
            if (controller == null) continue;
            var selection = select(controller, names, bind);
            var uv = SurfaceRules.coordinates(controller.uvAnimation(), numbers);
            var visible = SurfaceRules.visibility(controller.partVisibility(),
                    expression -> numbers.evaluate(expression) != 0, Visibility::new);
            float light = numbers.evaluate(controller.lightColorMultiplierExpression());
            var surface = new Surface(selection, textures(controller, names), visible,
                    uv.offsetU(), uv.offsetV(), uv.scaleU(), uv.scaleV(), light);
            if (!surface.drawable()) continue;
            var colors = new LinkedHashMap<String, Tint>();
            for (var entry : controller.colors().entrySet())
                colors.put(entry.getKey(), Pass.tint(entry.getValue(), numbers));
            result.add(new Layer(controller, surface, Map.copyOf(colors)));
        }
        return List.copyOf(result);
    }

    /**
     * Select geometry before animation and finish all active draws afterwards. Read-only controllers
     * can also select textures before animation. Always sample the actor once, even if all draws are hidden.
     * Supply the traversal order of the selected geometry to resolve material patterns into per-bone values.
     * Active damage and fire tints use q.is_hurt and q.is_on_fire. A null lookup preserves
     * pattern rules, host-defined array expansion and all tints for hosts that resolve them later.
     */
    public static <E extends Exception> List<Layer> layers(BedrockActorData entity,
            Map<String, BedrockRenderController> controllers, Names<E> names,
            Consumer<Map<String, String[]>> bind, Molang.Numbers<E> numbers,
            Function<String, RenderBoneOrder> bones, Timing timing, Runnable animate) throws E {
        var passes = new ArrayList<Pass>();
        for (var reference : entity.controllers()) {
            if (!reference.condition().isBlank() && numbers.evaluate(reference.condition()) == 0) continue;
            var controller = controllers.get(reference.identifier());
            if (controller != null) passes.add(prepare(controller, names, bind, timing, bones));
        }
        animate.run();
        Condition<E> condition = expression -> numbers.evaluate(expression) != 0;
        // Cached draws read all lights, then each UV and tint, before any visibility rule runs.
        Shading[] cached = null;
        if (!timing.deferredTextures() && passes.size() > 1) {
            var lights = new float[passes.size()];
            for (int i = 0; i < passes.size(); i++)
                lights[i] = passes.get(i).light(bind, numbers);
            cached = new Shading[passes.size()];
            for (int i = 0; i < passes.size(); i++) {
                var pass = passes.get(i);
                bind.accept(pass.textureArrays);
                cached[i] = pass.shade(numbers, lights[i], condition);
            }
        }
        var result = new ArrayList<Layer>(passes.size());
        for (int i = 0; i < passes.size(); i++) {
            var pass = passes.get(i);
            if (cached != null) bind.accept(pass.textureArrays);
            var shading = cached != null ? cached[i] : pass.shade(numbers, pass.light(bind, numbers), condition);
            var surface = pass.finish(names, bind, shading, condition, passes);
            if (!surface.drawable()) continue;
            result.add(new Layer(pass.controller, surface, shading.colors()));
        }
        return List.copyOf(result);
    }

    private static <E extends Exception> Float channel(String source, Molang.Numbers<E> numbers) throws E {
        return source == null ? null : numbers.evaluate(source);
    }
}
