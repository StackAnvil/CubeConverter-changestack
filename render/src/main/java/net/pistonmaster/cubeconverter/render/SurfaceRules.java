package net.pistonmaster.cubeconverter.render;

import net.pistonmaster.cubeconverter.animation.Molang;

import java.util.ArrayList;
import java.util.List;

public final class SurfaceRules {
    private SurfaceRules() {}

    public interface Uv {
        String offsetU();
        String offsetV();
        String scaleU();
        String scaleV();
    }

    public interface Rule {
        String pattern();
        String expression();
    }

    @FunctionalInterface
    public interface Condition<E extends Exception> {
        boolean test(String expression) throws E;
    }

    @FunctionalInterface
    public interface Visibility<T> {
        T create(String pattern, boolean visible);
    }

    public record Surface<T>(float offsetU, float offsetV, float scaleU, float scaleV, float light,
                          List<T> visibility) {}

    /** Read lighting before UVs and visibility since each expression can update actor variables. */
    public static <T, E extends Exception> Surface<T> evaluate(Uv uv, List<? extends Rule> rules, String light,
            Molang.Numbers<E> numbers, Condition<E> condition, Visibility<T> factory) throws E {
        float multiplier = numbers.evaluate(light);
        var transform = coordinates(uv, numbers);
        return new Surface<>(transform.offsetU(), transform.offsetV(), transform.scaleU(), transform.scaleV(),
                multiplier, visibility(rules, condition, factory));
    }

    public record Coordinates(float offsetU, float offsetV, float scaleU, float scaleV) {}

    public static <E extends Exception> Coordinates coordinates(Uv uv, Molang.Numbers<E> numbers) throws E {
        return new Coordinates(numbers.evaluate(uv.offsetU()), numbers.evaluate(uv.offsetV()),
                numbers.evaluate(uv.scaleU()), numbers.evaluate(uv.scaleV()));
    }

    public static <T, E extends Exception> List<T> visibility(List<? extends Rule> rules, Condition<E> condition,
                                                             Visibility<T> factory) throws E {
        var result = new ArrayList<T>();
        for (var rule : rules)
            result.add(factory.create(rule.pattern(), condition.test(rule.expression())));
        return List.copyOf(result);
    }
}
