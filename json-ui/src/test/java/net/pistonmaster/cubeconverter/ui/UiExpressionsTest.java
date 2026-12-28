package net.pistonmaster.cubeconverter.ui;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonPrimitive;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class UiExpressionsTest {
    @Test
    void resolvesVariablesWithoutEnablingClientRecovery() {
        var bindings = new UiBindings();
        assertEquals(7, bindings.resolveValue(new JsonPrimitive("($count * 2 + 1)"),
                Map.of("$count", new JsonPrimitive(3)), 0).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(1 + 2))", Map.of()));
    }

    @Test
    void keepsFormattedCountersWhenRemovingMenuMarkers() {
        for (String counter : new String[]{"1.16K", "1,160", "12/35"}) {
            assertEquals(counter, UiExpressions.evaluate("(#hover_text - '`' - '§r' - '§f' - '§o' - '>0' - '>1')",
                    Map.of("#hover_text", new JsonPrimitive("§r" + counter + ">0"))).getAsString());
        }
        assertEquals(123, UiExpressions.evaluate("('00123>0' - '>0')", Map.of()).getAsInt());
    }
}
