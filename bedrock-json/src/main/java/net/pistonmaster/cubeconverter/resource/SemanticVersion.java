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
package net.pistonmaster.cubeconverter.resource;

import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodecs;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;

import java.util.List;
import java.util.regex.Pattern;

/** Bedrock allows a missing minor or patch number. Build metadata never breaks a tie. */
record SemanticVersion(FormatVersion number, List<String> prerelease) implements Comparable<SemanticVersion> {
    static final SemanticVersion BASE = release(new FormatVersion(0, 0, 0));

    static SemanticVersion release(FormatVersion number) {
        return new SemanticVersion(number, List.of());
    }

    private static final Pattern IDENTIFIER = Pattern.compile("[0-9A-Za-z-]+");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+");
    private static final Pattern COMPONENT = Pattern.compile("0|[1-9][0-9]{0,4}");

    static final JsonDecoder<SemanticVersion> DECODER = JsonDecoder.of(input -> {
        String text = JsonCodecs.STRING.decode(input);
        int plus = text.indexOf('+');
        if (plus >= 0) {
            identifiers(text.substring(plus + 1), false);
            text = text.substring(0, plus);
        }
        int dash = text.indexOf('-');
        List<String> prerelease = List.of();
        if (dash >= 0) {
            prerelease = identifiers(text.substring(dash + 1), true);
            text = text.substring(0, dash);
        }
        String[] parts = text.split("\\.", -1);
        if (parts.length < 3 && (dash >= 0 || plus >= 0)) throw input.expected("full version before a suffix");
        if (parts.length > 3) throw input.expected("semantic version");
        int[] number = new int[3];
        for (int i = 0; i < parts.length; i++) {
            if (!COMPONENT.matcher(parts[i]).matches()) throw input.expected("semantic version");
            number[i] = Integer.parseInt(parts[i]);
            if (number[i] > 65535) throw input.expected("16-bit version component");
        }
        return new SemanticVersion(new FormatVersion(number[0], number[1], number[2]), prerelease);
    });

    private static List<String> identifiers(String value, boolean prerelease) {
        var parts = List.of(value.split("\\.", -1));
        for (var part : parts) {
            if (!IDENTIFIER.matcher(part).matches()
                    || prerelease && part.length() > 1 && part.startsWith("0") && NUMBER.matcher(part).matches())
                throw new IllegalArgumentException("Invalid semantic version suffix");
        }
        return parts;
    }

    @Override public int compareTo(SemanticVersion other) {
        int order = number.compareTo(other.number);
        if (order != 0) return order;
        if (prerelease.isEmpty() != other.prerelease.isEmpty()) return prerelease.isEmpty() ? 1 : -1;
        for (int i = 0; i < Math.min(prerelease.size(), other.prerelease.size()); i++) {
            String left = prerelease.get(i);
            String right = other.prerelease.get(i);
            if (left.equals(right)) continue;
            boolean numeric = NUMBER.matcher(left).matches();
            if (numeric != NUMBER.matcher(right).matches()) return numeric ? -1 : 1;
            if (numeric && left.length() != right.length()) return Integer.compare(left.length(), right.length());
            return left.compareTo(right);
        }
        return Integer.compare(prerelease.size(), other.prerelease.size());
    }
}
