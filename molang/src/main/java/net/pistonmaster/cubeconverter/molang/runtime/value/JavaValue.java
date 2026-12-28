/*
 * This file is part of mocha, licensed under the MIT license
 *
 * Copyright (c) 2021-2025 Unnamed Team
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package net.pistonmaster.cubeconverter.molang.runtime.value;

import net.pistonmaster.cubeconverter.molang.runtime.Scope;

import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** An entity reference for the Molang arrow operator. A null reference skips the right operand. */
public final class JavaValue implements Value {
    private static final ObjectValue PRIVATE = name -> null;
    private final Object value;
    private final ObjectValue variables;

    /** Pass an opaque entity to host query callbacks without exposing the caller's variables. */
    public JavaValue(Object value) {
        this.value = value;
        this.variables = PRIVATE;
    }

    /**
     * Reference an actor's queries and the variables marked public in its scripts.variables map.
     * The declaration set is fixed, but each read observes the actor's current value.
     */
    public JavaValue(final Scope actor, final Map<String, String> declarations) {
        this.value = actor;
        final Set<String> names = new HashSet<>();
        for (final var entry : declarations.entrySet()) {
            final String key = entry.getKey();
            // Bedrock rejects the whole table on a bad entry. Private variables are omitted.
            if (!key.startsWith("variable.") || !"public".equals(entry.getValue())) {
                this.variables = PRIVATE;
                return;
            }
            names.add(key.substring("variable.".length()).toLowerCase(Locale.ROOT));
        }
        this.variables = name -> {
            if (!names.contains(name.toLowerCase(Locale.ROOT))) return null;
            return actor.get("variable") instanceof ObjectValue variables ? variables.getProperty(name) : null;
        };
    }

    /** The target's read-only variable binding. */
    public ObjectValue variables() {
        return this.variables;
    }

    public Object value() {
        return value;
    }
}
