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

import net.pistonmaster.cubeconverter.model.element.Bone;
import net.pistonmaster.cubeconverter.resource.BedrockNames;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Cache the two script traversal orders for a selected geometry. */
public record RenderBoneOrder(List<String> visibility, List<String> materials) {
    public RenderBoneOrder {
        visibility = List.copyOf(visibility);
        materials = List.copyOf(materials);
    }

    private record Link(String name, String parent) {}

    public static RenderBoneOrder of(Iterable<Bone> bones) {
        var named = new HashMap<String, Bone>();
        var folded = new HashMap<String, String>();
        var names = new ArrayList<String>();
        for (var bone : bones) {
            String name = bone.getName();
            if (named.putIfAbsent(name, bone) != null) continue;
            names.add(name);
            folded.merge(BedrockNames.lowercase(name), name, (first, second) -> "");
        }
        // Composed parts may differ only by case. Sort by folded name but keep both identities.
        names.sort(Comparator.comparing(BedrockNames::lowercase));
        var roots = new ArrayList<String>();
        var children = new HashMap<String, List<String>>();
        var pending = new ArrayDeque<Link>();
        var forward = new HashSet<String>();
        for (String name : names) {
            String parent = named.get(name).getParent();
            if (parent != null && !named.containsKey(parent)) parent = folded.get(BedrockNames.lowercase(parent));
            if (parent == null || parent.isEmpty() || parent.equals(name)) roots.add(name);
            else if (!children.containsKey(parent)) {
                // A forward parent attaches on the reverse pass. Earlier siblings reach it in reverse order.
                forward.add(name);
                pending.push(new Link(name, parent));
            } else if (forward.contains(parent)) {
                // A child sorted after that parent must wait until the following forward pass.
                pending.addLast(new Link(name, parent));
            } else children.get(parent).add(name);
            children.put(name, new ArrayList<>());
        }
        for (var link : pending) children.get(link.parent).add(link.name);
        // Visibility starts at roots. Material assignment can start at any named part and
        // visits its descendants before the next unassigned name.
        return new RenderBoneOrder(traverse(roots, children), traverse(names, children));
    }

    private static List<String> traverse(List<String> starts, Map<String, List<String>> children) {
        var visited = new LinkedHashSet<String>();
        var stack = new ArrayDeque<String>(starts);
        while (!stack.isEmpty()) {
            String bone = stack.pop();
            if (!visited.add(bone)) continue;
            var parts = children.get(bone);
            for (int i = parts.size() - 1; i >= 0; i--) stack.push(parts.get(i));
        }
        return List.copyOf(visited);
    }
}
