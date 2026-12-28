/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.data.bedrock.controller;

import net.pistonmaster.cubeconverter.animation.Expression;
import net.pistonmaster.cubeconverter.data.bedrock.BedrockActorData;
import net.pistonmaster.cubeconverter.molang.MoLangEngine;
import net.pistonmaster.cubeconverter.molang.lexer.MolangLexer;
import net.pistonmaster.cubeconverter.molang.lexer.TokenKind;
import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** Optional MoLang integration. Each actor keeps its own scope and compiled expressions. */
public final class ActorRenderContext {
    public record Model(String key, String geometry, String texture) {}
    public record Selection(BedrockRenderController controller, String geometry, List<String> textures,
                            Map<String, String> materials, float lightMultiplier) {}

    private final BedrockActorData actor;
    private final MoLangEngine.CompiledExpressions expressions;
    private final Map<String, String> geometries;
    private final Map<String, String> textures;

    public ActorRenderContext(BedrockActorData actor, MoLangEngine.CompiledExpressions expressions, Scope scope) {
        this.actor = actor;
        this.expressions = expressions;
        var resources = actor.resources();
        geometries = bind(scope, "geometry", resources.geometries());
        textures = bind(scope, "texture", resources.textures());
        bind(scope, "material", resources.materials());
    }

    /**
     * Bedrock resolves read-only textures with the geometry. An assignment in a selector
     * or scale script moves texture evaluation after animation, even in an unused branch.
     * Compute this once when the actor's render controllers are bound.
     */
    public static RenderEvaluation.Timing timing(BedrockActorData entity,
            Map<String, BedrockRenderController> definitions) {
        boolean deferred = selectsTexturesAfterAnimation(entity, definitions);
        var skipped = new HashSet<String>();
        var keys = new HashMap<String, String>();
        for (var reference : entity.controllers()) {
            var controller = definitions.get(reference.identifier());
            if (controller == null) continue;
            for (var rule : controller.partVisibility()) keys.computeIfAbsent(rule.expression(), ActorRenderContext::groupKey);
            for (var rule : controller.materialAssignments()) keys.computeIfAbsent(rule.expression(), ActorRenderContext::groupKey);
            // Read-only draws still expose their tint to the host but do not run base color writes.
            var c = controller.colors().get("color");
            if (!deferred && c != null && (assigns(c.red()) || assigns(c.green()) || assigns(c.blue()) || assigns(c.alpha())))
                skipped.add(controller.identifier());
        }
        return new RenderEvaluation.Timing(deferred, skipped, keys);
    }

    private static String groupKey(String source) {
        try {
            var expression = MoLangEngine.parse(source);
            if (MoLangEngine.isConstantNumber(expression))
                return Float.toString(MoLangEngine.eval(Scope.standard(), expression).getAsNumber());
        } catch (IOException malformed) {
            // An unused rule should not fail binding. Report errors only when the rule wins.
        }
        // Scripts group by spelling, including whitespace and the exact case of quoted text.
        String lower = BedrockNames.lowercase(source);
        if (lower.equals(source) || source.indexOf('\'') < 0) return lower;
        var key = lower.toCharArray();
        boolean quoted = false;
        for (int i = 0; i < key.length; i++) {
            if (key[i] == '\'') quoted = !quoted;
            else if (quoted) key[i] = source.charAt(i);
        }
        return new String(key);
    }

    private static boolean selectsTexturesAfterAnimation(BedrockActorData entity,
            Map<String, BedrockRenderController> definitions) {
        var scale = entity.scripts().scale();
        if (assigns(scale.scale()) || assigns(scale.scaleX()) || assigns(scale.scaleY()) || assigns(scale.scaleZ()))
            return true;
        if (entity.options().heldItemScaleExpression() instanceof Expression.Script item && assigns(item.source())) return true;
        for (var reference : entity.controllers()) {
            var controller = definitions.get(reference.identifier());
            if (controller != null && (assigns(reference.condition()) || writesSelector(controller))
                    && !alwaysDisabled(reference.condition())) return true;
        }
        return false;
    }

    private static boolean writesSelector(BedrockRenderController controller) {
        if (assigns(controller.geometryExpression())) return true;
        for (var group : List.of(controller.geometries(), controller.materials(), controller.textures()))
            for (var array : group) if (array.values().stream().anyMatch(ActorRenderContext::assigns)) return true;
        for (var material : controller.materialAssignments()) if (assigns(material.expression())) return true;
        return controller.textureExpressions().stream().anyMatch(ActorRenderContext::assigns);
    }

    private static boolean alwaysDisabled(String condition) {
        if (condition.isBlank()) return false;
        try {
            var expression = MoLangEngine.parse(condition);
            return MoLangEngine.isConstantNumber(expression)
                    && !MoLangEngine.eval(Scope.standard(), expression).getAsBoolean();
        } catch (IOException malformed) {
            // The caller reports invalid conditions when it selects the layers.
            return false;
        }
    }

    private static boolean assigns(String source) {
        if (source == null || source.indexOf('=') < 0) return false;
        try (var lexer = MolangLexer.lexer(source)) {
            for (var kind = lexer.next().kind(); kind != TokenKind.EOF; kind = lexer.next().kind())
                if (kind == TokenKind.EQ) return true;
            return false;
        } catch (IOException malformed) {
            // Only report a malformed expression when its controller is actually selected.
            return true;
        }
    }

    private static Map<String, String> bind(Scope scope, String name, Map<String, String> aliases) {
        var binding = new MutableObjectBinding();
        var inverse = new HashMap<String, String>();
        aliases.forEach((key, value) -> {
            binding.set(key, Value.of(value));
            inverse.putIfAbsent(value, key);
        });
        binding.block();
        scope.set(name, binding);
        return inverse;
    }

    public String key(String geometry, String texture) {
        String model = geometries.get(geometry);
        String image = textures.get(texture);
        return model == null || image == null ? null : model + "_" + image;
    }

    /** Run pre-animation once before selecting models. The host can report a bad script and continue. */
    public List<Model> frame(Scope scope, Map<String, BedrockRenderController> controllers,
                             BiConsumer<String, Exception> report) throws IOException {
        try {
            expressions.runPreAnimation(scope, actor.scripts().preAnimation());
        } catch (IOException error) {
            report.accept("pre_animation", error);
        }
        return models(scope, controllers, report);
    }

    /** Resolve all texture passes without evaluating material or lighting expressions. */
    public List<Model> models(Scope scope, Map<String, BedrockRenderController> controllers,
                              BiConsumer<String, Exception> invalidCondition) throws IOException {
        var models = new ArrayList<Model>();
        for (var selection : evaluate(scope, controllers, false, invalidCondition)) {
            for (String texture : selection.textures()) {
                String key = key(selection.geometry(), texture);
                if (key != null) models.add(new Model(key, selection.geometry(), texture));
            }
        }
        return models;
    }

    public List<Selection> evaluate(Scope scope, Map<String, BedrockRenderController> controllers, boolean shading,
                                    BiConsumer<String, Exception> invalidCondition) throws IOException {
        record Draw(BedrockRenderController controller, String geometry, List<String> earlyTextures) {}
        var draws = new ArrayList<Draw>();
        boolean deferred = selectsTexturesAfterAnimation(actor, controllers);
        for (var reference : actor.controllers()) {
            var controller = controllers.get(reference.identifier());
            if (controller == null) continue;
            try {
                if (!reference.condition().isBlank() && !expressions.eval(scope, reference.condition()).getAsBoolean()) continue;
            } catch (IOException | RuntimeException error) {
                invalidCondition.accept(reference.identifier(), error);
                continue;
            }
            var geometryScope = arrays(expressions, scope, controller.geometries(), "geometry.");
            String geometry = expressions.eval(geometryScope, controller.geometryExpression()).getAsString();
            draws.add(new Draw(controller, geometry, deferred ? null : textures(scope, controller)));
        }

        var result = new ArrayList<Selection>(draws.size());
        for (var draw : draws) {
            var controller = draw.controller();
            float light = shading ? (float) expressions.eval(scope, controller.lightColorMultiplierExpression()).getAsNumber() : 1F;
            var images = deferred ? textures(scope, controller) : draw.earlyTextures();
            Map<String, String> materials = shading ? materials(expressions, scope, controller) : Map.of();
            result.add(new Selection(controller, draw.geometry(), images, materials, light));
        }
        return result;
    }

    private List<String> textures(Scope scope, BedrockRenderController controller) throws IOException {
        var textureScope = arrays(expressions, scope, controller.textures(), "texture.");
        var images = new ArrayList<String>();
        for (String source : controller.textureExpressions()) {
            images.add(expressions.eval(textureScope, source).getAsString());
        }
        return List.copyOf(images);
    }

    public static Map<String, String> materials(MoLangEngine.CompiledExpressions expressions, Scope scope,
                                                BedrockRenderController controller) throws IOException {
        var materialScope = arrays(expressions, scope, controller.materials(), "material.");
        var materials = new LinkedHashMap<String, String>();
        for (var assignment : controller.materialAssignments()) {
            String material = expressions.eval(materialScope, assignment.expression()).getAsString();
            // The final declaration sets both priority and value.
            materials.remove(assignment.pattern());
            materials.put(assignment.pattern(), material);
        }
        return Collections.unmodifiableMap(materials);
    }

    private static Scope arrays(MoLangEngine.CompiledExpressions expressions, Scope scope,
                                List<BedrockRenderController.Array> arrays, String resource) throws IOException {
        var binding = new MutableObjectBinding();
        RenderEvaluation.arrays(arrays, source -> expressions.eval(scope, source).getAsString(), resource)
                .forEach((name, values) -> binding.set(name, Value.of(values)));
        binding.block();
        Scope copy = scope.copy();
        copy.set("array", binding);
        return copy;
    }
}
