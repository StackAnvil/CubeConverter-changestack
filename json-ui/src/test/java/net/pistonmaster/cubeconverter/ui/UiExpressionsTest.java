package net.pistonmaster.cubeconverter.ui;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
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
    void negatingAnIntegerKeepsDivisionIntegralOnEitherSide() {
        var input = Map.<String, JsonElement>of("$count", new JsonPrimitive(3));
        assertEquals(-1, UiExpressions.evaluate("(-$count / 2)", input).getAsDouble());
        assertEquals(-1, UiExpressions.evaluate("(3 / (-2))", input).getAsDouble());
        assertEquals(-1, UiExpressions.evaluate("(-(1 + 2) / 2)", input).getAsDouble());
        assertEquals(-.25, UiExpressions.evaluate("(-.5 / 2)", input).getAsDouble());
    }

    @Test
    void mixedOrderingComparesPresenceWithoutTreatingNumericStringsAsNumbers() {
        assertFalse(UiExpressions.evaluate("('1' < 2)", Map.of()).getAsBoolean());
        assertFalse(UiExpressions.evaluate("(2 < '5')", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("(0 < '0')", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("('idle' > false)", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("('' < -1)", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("('10' < '2')", Map.of()).getAsBoolean());
        assertFalse(UiExpressions.evaluate("('1' = 1)", Map.of()).getAsBoolean());
    }

    @Test
    void numericOrderingUsesTheSameFloatPrecisionAsEquality() {
        var values = Map.<String, JsonElement>of("#count", new JsonPrimitive(16_777_217));
        assertTrue(UiExpressions.evaluate("(#count = 16777216)", values).getAsBoolean());
        assertFalse(UiExpressions.evaluate("(16777216 < #count)", values).getAsBoolean());
        assertFalse(UiExpressions.evaluate("(#count > 16777216)", values).getAsBoolean());
        assertTrue(UiExpressions.evaluate("(#count < 16777218)", values).getAsBoolean());
        assertEquals(1, UiExpressions.evaluate("(#count - 16777216)", values).getAsInt());
        assertEquals(0, UiExpressions.evaluate("((#count + .5) - 16777216)", values).getAsFloat());
    }

    @Test
    void integerOperationsKeepTheLowThirtyTwoBitsBeforeComparison() {
        assertTrue(UiExpressions.evaluate("(2147483647 + 1 < 0)", Map.of()).getAsBoolean());
        assertEquals(-2, UiExpressions.evaluate("(2147483647 * 2)", Map.of()).getAsInt());
        assertEquals(1, UiExpressions.evaluate("(2147483647 * 2147483647)", Map.of()).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(1 / 0)", Map.of()));
    }

    @Test
    void inclusiveOrderingRequiresAnExplicitEqualityCondition() {
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(1 <= 2)", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(2 >= 1)", Map.of()));
        assertTrue(UiExpressions.evaluate("(1 < 1 or 1 = 1)", Map.of()).getAsBoolean());
    }

    @Test
    void generatedNumbersUseTheSamePrefixRulesAsLiterals() {
        assertEquals(1, UiExpressions.evaluate("('1' + '.5')", Map.of()).getAsDouble());
        assertEquals(-3, UiExpressions.evaluate("('-3.5x' - 'x')", Map.of()).getAsDouble());
        assertEquals(1, UiExpressions.evaluate("('%.3s' * '1.5x')", Map.of()).getAsDouble());
        assertEquals(.5, UiExpressions.evaluate("('.' + '5')", Map.of()).getAsDouble());
        assertEquals(.75, UiExpressions.evaluate("($scale / 2)", Map.of("$scale", new JsonPrimitive(1.5F))).getAsDouble());
    }

    @Test
    void numericPrefixesFallBackToFloatAfterAnAbsentOrOutOfRangeInteger() {
        assertEquals(.5, UiExpressions.evaluate("(.5points)", Map.of()).getAsDouble());
        assertEquals(5, UiExpressions.evaluate("('.5e1x' + '')", Map.of()).getAsDouble());
        assertEquals(-.5, UiExpressions.evaluate("(' -.5x' + '')", Map.of()).getAsDouble());
        assertEquals(2147483648D, UiExpressions.evaluate("('2147483648' + '')", Map.of()).getAsDouble());
        assertEquals(4, UiExpressions.evaluate("('4e3' + '')", Map.of()).getAsInt());
    }

    @Test
    void generatedBooleansIgnoreCaseWhileQuotedTextStaysText() {
        assertTrue(UiExpressions.evaluate("(('TRUE' + '') = 2)", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("(('False' + '') = 0)", Map.of()).getAsBoolean());
        assertFalse(UiExpressions.evaluate("('FALSE' = false)", Map.of()).getAsBoolean());
    }

    @Test
    void formatArgumentsCanProvideBooleansAndRecognizeYesOrNo() {
        assertTrue(UiExpressions.evaluate("('plain' * true)", Map.of()).getAsJsonPrimitive().isBoolean());
        assertTrue(UiExpressions.evaluate("('%.1s' * true = 't')", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("('%.3s' * 'YES!' = 2)", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("(('n' + 'o') = 0)", Map.of()).getAsBoolean());
        assertTrue(UiExpressions.evaluate("('plain' * 2 = '')", Map.of()).getAsBoolean());
        assertEquals(2, UiExpressions.evaluate("(2 * 'plain')", Map.of()).getAsInt());
    }

    @Test
    void stringMultiplicationTruncatesOnlyWithABytePrecisionAndNeverPads() {
        var text = Map.<String, JsonElement>of("#title", new JsonPrimitive("Back"));
        assertTrue(UiExpressions.evaluate("(('%0700s' * #title) = #title)", text).getAsBoolean());
        assertEquals("Back", UiExpressions.evaluate("('%6s' * #title)", text).getAsString());
        assertEquals("Back", UiExpressions.evaluate("('%6.2s' * #title)", text).getAsString());
        assertEquals("Ba", UiExpressions.evaluate("('%.2s' * #title)", text).getAsString());
        assertEquals("é", UiExpressions.evaluate("('%.2s' * 'éé')", text).getAsString());
        assertEquals("", UiExpressions.evaluate("('%.0s' * 'abc')", text).getAsString());
    }

    @Test
    void stringSubtractionRemovesBooleanTextAndPreservesANumericLeftOperand() {
        assertEquals("", UiExpressions.evaluate("('true' - true)", Map.of()).getAsString());
        assertEquals("AB", UiExpressions.evaluate("('AfalseBfalse' - false)", Map.of()).getAsString());
        assertEquals("number1", UiExpressions.evaluate("('number1' - 1)", Map.of()).getAsString());
        assertEquals(1.5, UiExpressions.evaluate("($amount - 'x')", Map.of("$amount", new JsonPrimitive(1.5F))).getAsDouble());
    }

    @Test
    void concatenationAppendsIntegersAndBooleansButSkipsFloatsOnEitherSide() {
        var values = Map.<String, JsonElement>of("#progress", new JsonPrimitive(1.5F));
        assertEquals("item", UiExpressions.evaluate("('item' + #progress)", values).getAsString());
        assertEquals("item", UiExpressions.evaluate("(.5 + 'item')", values).getAsString());
        assertEquals("item2", UiExpressions.evaluate("('item' + 2)", values).getAsString());
        assertEquals("itemtrue", UiExpressions.evaluate("('item' + true)", values).getAsString());
    }

    @Test
    void precisionReadsAnUnsignedByteCountOnlyInsideADotFormat() {
        assertEquals("a", UiExpressions.evaluate("('%.000001s' * 'abcdef')", Map.of()).getAsString());
        assertEquals("ab", UiExpressions.evaluate("('%.2xs' * 'abcdef')", Map.of()).getAsString());
        assertEquals("a", UiExpressions.evaluate("('%.+1s' * 'abcdef')", Map.of()).getAsString());
        assertEquals("abcdef", UiExpressions.evaluate("('%.-1s' * 'abcdef')", Map.of()).getAsString());
        assertEquals("abcdef", UiExpressions.evaluate("('%.2s!' * 'abcdef')", Map.of()).getAsString());
    }

    @Test
    void stringDivisionCountsNonOverlappingMatchesInTheCurrentBinding() {
        var title = Map.<String, JsonElement>of("#title", new JsonPrimitive("abcabc"));
        assertEquals(2, UiExpressions.evaluate("(#title / 'ab')", title).getAsInt());
        assertEquals(0, UiExpressions.evaluate("(#title / 'abcd')", title).getAsInt());
        assertEquals(2, UiExpressions.evaluate("('aaaaa' / 'aa')", title).getAsInt());
        assertEquals(1, UiExpressions.evaluate("('ééé' / 'éé')", title).getAsInt());
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(#title / '')", title));
    }

    @Test
    void numericSubtractionStillCoercesTheLeadingNumberInAMixedLabel() {
        assertTrue(UiExpressions.evaluate("('0x' - 0 = '')", Map.of()).getAsBoolean());
    }

    @Test
    void keepsFormattedCountersWhenRemovingMenuMarkers() {
        for (String counter : new String[]{"1.16K", "1,160", "12/35"}) {
            assertEquals(counter, UiExpressions.evaluate("(#hover_text - '`' - '§r' - '§f' - '§o' - '>0' - '>1')",
                    Map.of("#hover_text", new JsonPrimitive("§r" + counter + ">0"))).getAsString());
        }
        assertEquals(123, UiExpressions.evaluate("('00123>0' - '>0')", Map.of()).getAsInt());
    }

    @Test
    void strippingMarkersEnforcesTheUtf8LimitOnMixedLabels() {
        var label = "1" + "é".repeat(1 << 19);
        assertThrows(IllegalArgumentException.class, () -> UiExpressions.evaluate("(#value - '§r')",
                Map.of("#value", new JsonPrimitive("§r" + label))));
    }
}
