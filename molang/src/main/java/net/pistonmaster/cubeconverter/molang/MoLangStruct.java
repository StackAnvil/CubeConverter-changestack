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
package net.pistonmaster.cubeconverter.molang;

import net.pistonmaster.cubeconverter.molang.runtime.util.CaseInsensitiveStringHashMap;
import net.pistonmaster.cubeconverter.molang.runtime.value.NumberValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectProperty;
import net.pistonmaster.cubeconverter.molang.runtime.value.ObjectValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.StringValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;

import java.util.Collections;
import java.util.Map;

/**
 * A variable can hold both a scalar and named children. A structure assignment copies
 * the entire tree. Share unchanged subtrees and replace only the path written by a script.
 */
record MoLangStruct(Value scalar, Map<String, ObjectProperty> entries) implements ObjectValue {

    static Value assign(final Value previous, final Value value) {
        return previous instanceof MoLangStruct struct && (value instanceof NumberValue || value instanceof StringValue)
            ? new MoLangStruct(value, struct.entries) : value;
    }

    /** Resolve an assignment path without reading a missing parent as an undefined variable. */
    static Value target(final Value owner, final String name) {
        if (!(owner instanceof ObjectValue parent)) {
            return Value.nil();
        }
        final Value child = parent.get(name);
        if (child instanceof MoLangStruct struct) {
            return new Target(parent, name, struct);
        }
        if (child instanceof ObjectValue) {
            // A host-provided object owns its members and write permissions.
            return child;
        }
        return new Target(parent, name, new MoLangStruct(child, Map.of()));
    }

    @Override
    public ObjectProperty getProperty(final String name) {
        return this.entries.get(name);
    }

    @Override
    public float getAsNumber() {
        return this.scalar.getAsNumber();
    }

    @Override
    public boolean getAsBoolean() {
        return this.scalar.getAsBoolean();
    }

    @Override
    public boolean isString() {
        return this.scalar.isString();
    }

    @Override
    public String getAsString() {
        return this.scalar.getAsString();
    }

    private record Target(ObjectValue parent, String key, MoLangStruct current) implements ObjectValue {
        @Override
        public ObjectProperty getProperty(final String name) {
            return this.current.getProperty(name);
        }

        @Override
        public boolean set(final String name, final Value value) {
            final Map<String, ObjectProperty> fields = new CaseInsensitiveStringHashMap<>(this.current.entries);
            fields.put(name, ObjectProperty.property(value, false));
            return this.parent.set(this.key, new MoLangStruct(this.current.scalar, Collections.unmodifiableMap(fields)));
        }
    }

}
