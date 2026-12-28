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

import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Fold ASCII only. Unicode case mapping would collapse distinct authored identifiers. */
public final class BedrockNames {
    private BedrockNames() {}

    public static String lowercase(String name) {
        for (int i = 0; i < name.length(); i++) {
            if (lowercase(name.charAt(i)) == name.charAt(i)) continue;
            char[] chars = name.toCharArray();
            for (; i < chars.length; i++) chars[i] = (char) lowercase(chars[i]);
            return new String(chars);
        }
        return name;
    }

    /** Actor dictionaries visit names in lexical order. Preserve discovery order for unrelated names. */
    public static Map<String, String> dictionaryKeys(Iterable<String> names) {
        var result = new LinkedHashMap<String, String>();
        for (String name : names)
            result.merge(lowercase(name), name, (a, b) -> a.compareTo(b) > 0 ? a : b);
        return result;
    }

    /** Resolve names within one actor dictionary before combining it with other files or overrides. */
    public static <T> Map<String, T> dictionary(Map<String, T> values) {
        return snapshot(values, dictionaryKeys(values.keySet()));
    }

    /** Look up by ASCII case, but iterate over the last authored spelling in discovery order. */
    public static <T> Map<String, T> index(Map<String, T> definitions) {
        var names = new LinkedHashMap<String, String>();
        for (String id : definitions.keySet()) names.put(lowercase(id), id);
        return snapshot(definitions, names);
    }

    private static <T> Map<String, T> snapshot(Map<String, T> definitions, Map<String, String> names) {
        var values = new LinkedHashMap<String, T>();
        for (String id : names.values()) values.put(id, definitions.get(id));
        // TeaVM's unmodifiableMap reads through entrySet instead of delegating get and containsKey.
        var entries = Collections.unmodifiableMap(values).entrySet();
        return new AbstractMap<>() {
            @Override public Set<Entry<String, T>> entrySet() { return entries; }
            @Override public boolean containsKey(Object key) {
                return key instanceof String name && names.containsKey(lowercase(name));
            }
            @Override public T get(Object key) {
                return key instanceof String name ? values.get(names.get(lowercase(name))) : null;
            }
        };
    }

    static int lowercase(final int character) {
        return character >= 'A' && character <= 'Z' ? character + 'a' - 'A' : character;
    }
}
