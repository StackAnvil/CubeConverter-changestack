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
import net.pistonmaster.cubeconverter.molang.runtime.value.ArrayValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.Function;
import net.pistonmaster.cubeconverter.molang.runtime.value.JavaValue;
import net.pistonmaster.cubeconverter.molang.runtime.value.MutableObjectBinding;
import net.pistonmaster.cubeconverter.molang.runtime.value.Value;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

class MoLangEntityReferenceTest {

    @Test
    void readsAnAttachableOwnersVariablesAndQueriesInItsOwnScope() throws IOException {
        final Scope actor = Scope.standard();
        final Scope item = Scope.standard();
        final var context = new MutableObjectBinding();
        context.set("owning_entity", new JavaValue(actor, Map.of("variable.Angle", "public")));
        item.set("c", context);
        final var query = new MutableObjectBinding();
        query.set("count", (Function<Object>) (ctx, args) -> Value.of(ctx.entity() == actor ? args.next().eval().getAsNumber() : 1));
        actor.set("q", query);
        MoLangEngine.eval(actor, "v.angle=7;");
        MoLangEngine.eval(item, "v.angle=2;");
        final var expression = MoLangEngine.parse("v.angle + c.owning_entity->v.angle * c.owning_entity->q.count(3)");
        assertEquals(23, MoLangEngine.eval(item, expression).getAsNumber());
        assertEquals(23, MoLangEngine.eval(item, new ArrayList<>(expression)).getAsNumber());
        assertEquals(7, MoLangEngine.eval(item, "v.actor=c.owning_entity; return v.actor->variable.angle;").getAsNumber());
    }

    @Test
    void exposesOnlyDeclaredVariablesAndReadsTheirLiveValues() throws IOException {
        final Scope actor = Scope.standard();
        final Scope item = Scope.standard();
        final var context = new MutableObjectBinding();
        context.set("owner", new JavaValue(actor, Map.of("variable.scale", "public")));
        item.set("c", context);
        MoLangEngine.eval(actor, "v.scale=7; v.x=3; v.y=9;");
        MoLangEngine.eval(item, "v.scale=2; v.x=4; v.y=8;");
        assertEquals(7, MoLangEngine.eval(item, "c.owner->v.scale").getAsNumber());
        MoLangEngine.eval(actor, "v.scale=5;");
        assertEquals(5, MoLangEngine.eval(item, "c.owner->variable.Scale").getAsNumber());
        assertEquals(3, MoLangEngine.eval(item, "c.owner->v.x + 3").getAsNumber());
        assertEquals(0, MoLangEngine.eval(item, "c.owner->v.x ?? 4").getAsNumber());
        assertEquals(1, MoLangEngine.eval(item, "c.owner->v.y.nested == 0").getAsNumber());
        assertEquals(4, MoLangEngine.eval(item, "c.missing->v.scale ?? 4").getAsNumber());
        assertThrows(IOException.class, () -> MoLangEngine.parse("c.owner->v.scale=5;"));
    }

    @Test
    void malformedDeclarationTablesKeepAllVariablesPrivate() throws IOException {
        final Scope actor = Scope.standard();
        final Scope item = Scope.standard();
        final var context = new MutableObjectBinding();
        item.set("c", context);
        MoLangEngine.eval(actor, "v.role=7; v.short=4;");
        for (final var table : List.of(
                Map.of("variable.role", "public", "v.short", "public"),
                Map.of("variable.role", "public", "variable.short", "private"),
                Map.of("variable.role", "public", "Variable.short", "public"),
                Map.of("variable.role", "public", "variable.short", "PUBLIC"))) {
            context.set("owner", new JavaValue(actor, table));
            assertEquals(1, MoLangEngine.eval(item, "c.owner->v.role == 0 && c.owner->v.short == 0").getAsNumber());
        }
    }

    @Test
    void readsPublicFieldsOnEachActorInAForEachLoop() throws IOException {
        final Scope item = Scope.standard();
        final var context = new MutableObjectBinding();
        item.set("c", context);
        final var owners = new Value[2];
        for (int i = 0; i < owners.length; i++) {
            final Scope actor = Scope.standard();
            final var info = new MutableObjectBinding();
            info.set("count", Value.of(i + 2));
            ((MutableObjectBinding) actor.get("v")).set("info", info);
            owners[i] = new JavaValue(actor, Map.of("variable.info", "public"));
        }
        context.set("owners", ArrayValue.of(owners));
        assertEquals(5, MoLangEngine.eval(item, """
                v.sum = 0;
                for_each(t.owner, c.owners, { v.sum = v.sum + t.owner->v.info.count; });
                return v.sum;
                """).getAsNumber());
    }

    @Test
    void aNullEntityReferenceSkipsItsQueryAndReturnsZero() throws IOException {
        final Scope scope = Scope.standard();
        final var context = new MutableObjectBinding();
        context.set("target", new JavaValue(null));
        scope.set("c", context);
        final var query = new MutableObjectBinding();
        query.set("unreachable", (Function<Object>) (ctx, args) -> fail("Visited the missing actor"));
        scope.set("q", query);
        assertEquals(5, MoLangEngine.eval(scope, "5 + c.target->q.unreachable(1)").getAsNumber());
    }

    @Test
    void passesOpaqueHostEntitiesToTheExistingQueryCallbacks() throws IOException {
        final Scope scope = Scope.standard();
        final var query = new MutableObjectBinding();
        query.set("actor", (Function<Object>) (ctx, args) -> new JavaValue((int) args.next().eval().getAsNumber()));
        query.set("id", (Function<Object>) (ctx, args) -> ctx.entity() == null ? args.next().eval() : Value.of(ctx.entity()));
        scope.set("q", query);
        assertEquals(42, MoLangEngine.eval(scope, "q.actor(42)->q.id(0)").getAsNumber());
        MoLangEngine.eval(scope, "v.x=5;");
        assertEquals(1, MoLangEngine.eval(scope, "q.actor(42)->v.x == 0").getAsNumber());
    }

}
