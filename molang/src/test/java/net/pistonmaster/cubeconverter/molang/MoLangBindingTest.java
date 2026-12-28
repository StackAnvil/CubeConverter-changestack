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

import net.pistonmaster.cubeconverter.molang.runtime.Scope;
import net.pistonmaster.cubeconverter.molang.runtime.util.CaseInsensitiveStringHashMap;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoLangBindingTest {

    @Test
    void scriptWritesCanBeEnumeratedWithoutBypassingBindingLocks() throws Exception {
        final Scope scope = Scope.standard();
        final var bindings = scope.entries();
        final var variables = (MutableObjectBinding) scope.get("variable");
        MoLangEngine.eval(scope, "v.Speed=2; v.title='Test';");
        final var entries = variables.entries();
        assertEquals(Set.of("speed", "title"), entries.keySet());
        assertEquals(2, entries.get("SPEED").value().getAsNumber());
        assertEquals("Test", entries.get("title").value().getAsString());
        variables.block();
        scope.readOnly(true);
        assertThrows(UnsupportedOperationException.class, () -> entries.entrySet().iterator().next().setValue(null));
        assertThrows(UnsupportedOperationException.class, () -> bindings.remove("variable"));
        assertEquals(2, MoLangEngine.eval(scope, "variable.speed").getAsNumber());
    }

    @Test
    void copyingTemporaryAndOrdinaryBindingsPreservesTheCurrentValues() {
        final var temporary = new MoLangEngine.Temporaries();
        final var variables = new MutableObjectBinding();
        temporary.set(temporary.memberSlot("ticks"), 12F);
        temporary.set("Text", Value.of("ok"));
        temporary.set("deleted", Value.of(2));
        temporary.set("deleted", null);
        variables.setAllFrom(temporary);
        assertEquals(12F, variables.get("ticks").getAsNumber());
        assertEquals("ok", variables.get("text").getAsString());
        assertEquals(Set.of("ticks", "text"), temporary.entries().keySet());

        variables.set("ticks", Value.of(15));
        assertEquals(12F, temporary.get("ticks").getAsNumber());
        temporary.setAllFrom(variables);
        assertEquals(15F, temporary.get("ticks").getAsNumber());
        temporary.block();
        assertThrows(IllegalStateException.class, () -> temporary.setAllFrom(variables));
    }

    @Test
    @SuppressWarnings("unchecked")
    void removingNamesThroughClonedMapViewsLeavesTheSourceIntact() {
        final var names = new CaseInsensitiveStringHashMap<>(Map.of("One", 1, "Two", 2));
        assertEquals(2, names.keySet().size());
        assertEquals(2, names.entrySet().size());
        final var copy = (CaseInsensitiveStringHashMap<Integer>) names.clone();
        copy.keySet().remove("ONE");
        copy.entrySet().remove(Map.entry("TWO", 2));
        assertEquals(Map.of(), copy);
        assertEquals(Map.of("one", 1, "two", 2), names);
    }
}
