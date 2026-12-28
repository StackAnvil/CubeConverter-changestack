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

import net.pistonmaster.cubeconverter.molang.parser.ast.AccessExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.BinaryExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.BinaryExpression.Op;
import net.pistonmaster.cubeconverter.molang.parser.ast.CallExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.Expression;
import net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.IdentifierExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.TernaryConditionalExpression;
import net.pistonmaster.cubeconverter.molang.parser.ast.UnaryExpression;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression.ONE;
import static net.pistonmaster.cubeconverter.molang.parser.ast.FloatExpression.ZERO;

/** Bedrock stores a multiplier and an offset on a dynamic expression node. */
final class MoLangArithmetic {
    private static final FloatExpression NEGATIVE = FloatExpression.of(-1F);

    private MoLangArithmetic() {
    }

    static Expression simplify(final Expression expression, final int depth) throws IOException {
        return arithmetic(expression) ? term(expression, depth).expression() : expression;
    }

    private static boolean arithmetic(final Expression expression) {
        if (expression instanceof UnaryExpression unary) return unary.op() == UnaryExpression.Op.ARITHMETICAL_NEGATION;
        return expression instanceof BinaryExpression binary && switch (binary.op()) {
            case ADD, SUB, MUL, DIV -> true;
            default -> false;
        };
    }

    private static Term term(final Expression expression, final int depth) throws IOException {
        if (depth > MoLangParser.MAX_NESTING) throw new IOException("The Molang expression is too deeply nested");
        final Expression constant = MoLangControlFlow.numericConstant(expression, depth);
        if (constant != null) return Term.constant(constant);
        if (!arithmetic(expression)) return new Term(expression, readOnly(expression, depth));
        if (expression instanceof UnaryExpression unary) return term(unary.expression(), depth + 1).scale(NEGATIVE);

        final var binary = (BinaryExpression) expression;
        final Term a = term(binary.left(), depth + 1);
        final Term b = term(binary.right(), depth + 1);
        if (binary.op() == Op.ADD || binary.op() == Op.SUB) {
            // Flattening a balanced sum must not exceed the nesting limit of the emitted tree.
            if (a.constant() || b.constant() || a.readOnly && b.readOnly
                    && depth + a.size() + b.size() < MoLangParser.MAX_NESTING) {
                return sum(a, binary.op() == Op.SUB ? b.scale(NEGATIVE) : b);
            }
        }
        if (binary.op() == Op.MUL) {
            if (a.constant()) return b.scale(a.offset);
            if (b.constant()) return a.scale(b.offset);
        }
        return new Term(new BinaryExpression(binary.op(), a.expression(), b.expression()),
                (binary.op() == Op.MUL || binary.op() == Op.DIV) && a.readOnly && b.readOnly);
    }

    private static Expression combine(final Op op, final Expression a, final Expression b) {
        final Expression identity = op == Op.ADD ? ZERO : ONE;
        if (a == identity) return b;
        if (b == identity) return a;
        if (op == Op.MUL && a == ZERO) return ZERO;
        return MoLangControlFlow.quiet(new BinaryExpression(op, a, b));
    }

    // Only collect terms across reads and pure math. A call to a host function,
    // a write or an index expression must stay between the original reads.
    private static boolean readOnly(final Expression expression, final int depth) {
        if (depth > MoLangParser.MAX_NESTING) return false;
        if (expression instanceof FloatExpression) return true;
        if (expression instanceof AccessExpression access) return access.object() instanceof IdentifierExpression;
        return expression instanceof CallExpression call && call.function() instanceof AccessExpression function
                && function.object() instanceof IdentifierExpression object && object.name().equals("math")
                && MoLangMath.numeric(function.property())
                && call.arguments().stream().allMatch(argument -> readOnly(argument, depth + 1));
    }

    private static Term sum(final Term a, final Term b) {
        if (a.constant()) return b.shift(a.offset);
        if (b.constant()) return a.shift(b.offset);
        // Distribute a scale only when merging with another sum. Keep each offset
        // on its own node until that node is combined or cancelled.
        if (b.terms != null) {
            Term result = a;
            for (final Term term : b.terms) result = sum(result, term.scale(b.factor));
            return result.shift(b.offset);
        }
        final Term result = a.terms == null ? new Term(a) : a;
        if (result.factor != ONE) {
            for (final Term term : result.terms) term.scale(result.factor);
            result.factor = ONE;
        }
        if (b.variable != null) {
            for (int i = 0; i < result.terms.size(); i++) {
                final Term match = result.terms.get(i);
                if (!b.variable.equals(match.variable)) continue;
                match.factor = combine(Op.ADD, match.factor, b.factor);
                // A cancelled node also loses its own offset, even in (x + 3) - x.
                if (match.factor == ZERO) {
                    result.terms.remove(i);
                } else {
                    match.shift(b.offset);
                    if (!(match.factor instanceof FloatExpression) && match.offset != ZERO) {
                        match.offset = new TernaryConditionalExpression(match.factor, match.offset, ZERO);
                    }
                }
                if (result.terms.isEmpty()) return Term.constant(result.offset);
                if (result.terms.size() == 1) return result.terms.get(0).shift(result.offset);
                return result;
            }
        }
        result.terms.add(b);
        return result;
    }

    /** Temporary state owned by a single arithmetic subtree. */
    private static final class Term {
        private final Expression value;
        private final String variable;
        private final boolean readOnly;
        private final List<Term> terms;
        private Expression factor = ONE;
        private Expression offset = ZERO;

        private Term(final Expression value, final boolean readOnly) {
            this.value = value;
            this.variable = MoLangControlFlow.variableKey(value);
            this.readOnly = readOnly;
            this.terms = null;
        }

        private Term(final Term first) {
            this.value = null;
            this.variable = null;
            this.readOnly = true;
            this.terms = new ArrayList<>();
            this.terms.add(first);
        }

        private static Term constant(final Expression value) {
            return new Term(null, true).shift(value);
        }

        private boolean constant() {
            return value == null && terms == null;
        }

        private int size() {
            return terms == null ? 1 : terms.size();
        }

        private Term shift(final Expression amount) {
            offset = combine(Op.ADD, offset, amount);
            return this;
        }

        private Term scale(final Expression by) {
            factor = combine(Op.MUL, factor, by);
            offset = combine(Op.MUL, offset, by);
            return this;
        }

        private Expression expression() {
            if (constant()) return offset;
            Expression result = value;
            if (terms != null) {
                for (final Term term : terms) {
                    result = result == null ? term.expression() : new BinaryExpression(Op.ADD, result, term.expression());
                }
            }
            if (!(factor instanceof FloatExpression) || !(offset instanceof FloatExpression)) {
                // A constant math call can still depend on the host's math binding.
                return new CallExpression(new IdentifierExpression(MoLangControlFlow.WEIGHT), List.of(result, factor, offset));
            }
            if (factor != ONE) result = new BinaryExpression(Op.MUL, result, factor);
            return offset == ZERO ? result : new BinaryExpression(Op.ADD, result, offset);
        }
    }
}
