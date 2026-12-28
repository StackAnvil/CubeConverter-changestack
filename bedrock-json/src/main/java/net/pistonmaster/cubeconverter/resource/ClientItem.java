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

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.pistonmaster.cubeconverter.codec.CodecException;
import net.pistonmaster.cubeconverter.codec.FormatVersion;
import net.pistonmaster.cubeconverter.codec.JsonCodec;
import net.pistonmaster.cubeconverter.codec.JsonDecoder;
import net.pistonmaster.cubeconverter.codec.JsonInput;

import java.util.Map;
import java.util.function.Consumer;

import static net.pistonmaster.cubeconverter.codec.JsonCodecs.*;

/** Client item properties. Keep every authored icon variant for resource lookup. */
public record ClientItem(String identifier, Map<String, String> icons, String displayName,
                             boolean handEquipped, Cooldown cooldown, UseModifiers useModifiers) {
    private static final JsonDecoder<FormatVersion> VERSION = BedrockCodecs.FORMAT_VERSION
            .when(JsonObject.class::isInstance, BedrockCodecs.ENGINE_VERSION);
    private static final FormatVersion COOLDOWNS = new FormatVersion(1, 20, 10);
    private static final FormatVersion USE_SETTINGS = new FormatVersion(1, 20, 50);
    private static final FormatVersion STRICT_NUMBERS = new FormatVersion(1, 21, 40);
    private static final FormatVersion STRICT_NULLS = new FormatVersion(1, 26, 30);
    private static final FormatVersion START_USING = new FormatVersion(1, 26, 30);
    private static final FormatVersion NAMED_SOUNDS = new FormatVersion(1, 26, 50);

    public enum CooldownType { USE, ATTACK }
    public enum StartUsing { IF_FIRST, ALWAYS }

    public record Cooldown(String category, float duration, CooldownType type) {
        public Cooldown(String category, float duration) {
            this(category, duration, CooldownType.USE);
        }
    }

    public record UseModifiers(float movementModifier, boolean emitVibrations, Float useDuration,
                               StartUsing startUsing, String startSound) {
        public UseModifiers(float movementModifier, boolean emitVibrations, Float useDuration) {
            this(movementModifier, emitVibrations, useDuration, StartUsing.IF_FIRST, null);
        }
    }

    public static final JsonCodec<Cooldown> COOLDOWN = settings(JsonCodec.object(
            STRING.fieldOf("category", Cooldown::category),
            FLOAT.fieldOf("duration", Cooldown::duration),
            lowerCaseEnum(CooldownType.class).fieldOf("type", Cooldown::type).defaulted(CooldownType.USE),
            Cooldown::new));

    private static final JsonCodec<StartUsing> TRIGGER = lowerCaseEnum(StartUsing.class);
    private static final JsonCodec<StartUsing> START = JsonCodec.of(TRIGGER::encode, input ->
            supports(input.context().formatVersion(), START_USING) ? TRIGGER.decode(input) : StartUsing.IF_FIRST);

    private static final JsonCodec<String> START_SOUND = JsonCodec.of(STRING::encode, input -> {
        String sound = STRING.decode(input);
        if (supports(input.context().formatVersion(), NAMED_SOUNDS)) return sound;
        String event = BedrockNames.lowercase(sound);
        if (!LevelSoundEvents.NAMES.contains(event)) throw input.expected("level sound event");
        return event;
    });

    public static final JsonCodec<UseModifiers> USE_MODIFIERS = settings(JsonCodec.object(
            FLOAT.range(0F, 1F).fieldOf("movement_modifier", UseModifiers::movementModifier).defaulted(1F),
            BOOLEAN.fieldOf("emit_vibrations", UseModifiers::emitVibrations).defaulted(true),
            FLOAT.nonNegative().optionalFieldOf("use_duration", UseModifiers::useDuration),
            START.fieldOf("start_using", UseModifiers::startUsing).defaulted(StartUsing.IF_FIRST),
            START_SOUND.optionalFieldOf("start_sound", UseModifiers::startSound),
            UseModifiers::new));

    // Older component schemas omit null properties and allow numbers and booleans to mix.
    private static <T> JsonCodec<T> settings(JsonCodec<T> fields) {
        return JsonCodec.of(fields::encode, input -> {
            var version = input.context().formatVersion();
            if (supports(version, STRICT_NULLS)) return fields.decode(input);
            if (input.required().isJsonNull()) return null;
            boolean legacyNumbers = !supports(version, STRICT_NUMBERS);
            var properties = new JsonObject();
            for (var entry : input.object().entrySet()) {
                String name = entry.getKey();
                JsonElement value = entry.getValue();
                if (value.isJsonNull()) continue;
                properties.add(name, legacyNumbers ? legacyValue(name, value) : value);
            }
            return fields.decode(input.withValue(properties));
        });
    }

    private static JsonElement legacyValue(String name, JsonElement value) {
        if (!(value instanceof JsonPrimitive p)) return value;
        return switch (name) {
            case "emit_vibrations" -> p.isNumber() ? new JsonPrimitive(p.getAsDouble() != 0) : p;
            case "duration", "use_duration", "movement_modifier" -> p.isBoolean()
                    ? new JsonPrimitive(p.getAsBoolean() ? 1 : 0) : p;
            default -> p;
        };
    }

    private static boolean supports(FormatVersion version, FormatVersion since) {
        return version == null || version.compareTo(since) >= 0;
    }

    private static final JsonDecoder<String> VALUE = TEXT.primitiveOrDefault(null).wrappedOrDirect("value");
    private static final JsonDecoder<Map<String, String>> ICONS = STRING.membersWhere(ClientItem::isIconName)
            .required("textures").when(value -> value instanceof JsonObject object && object.get("textures") instanceof JsonObject,
                    STRING.when(ClientItem::isIconName, in -> null).wrappedOrDirect("texture")
                            .map(path -> path == null ? Map.of() : Map.of("default", path)));

    private static boolean isIconName(JsonElement value) {
        return value instanceof JsonPrimitive name && name.isString();
    }

    public static final JsonDecoder<ClientItem> DECODER = decoder(COOLDOWN, USE_MODIFIERS);

    static JsonDecoder<ClientItem> recovering(Consumer<CodecException> report) {
        return decoder(component(COOLDOWN, report), component(USE_MODIFIERS, report));
    }

    private static <T> JsonDecoder<T> component(JsonDecoder<T> decoder, Consumer<CodecException> report) {
        return input -> {
            try {
                return decoder.decode(input);
            } catch (CodecException failure) {
                report.accept(failure);
                return null;
            }
        };
    }

    private static JsonDecoder<ClientItem> decoder(JsonDecoder<Cooldown> cooldown, JsonDecoder<UseModifiers> useModifiers) {
        return JsonDecoder.of(input -> {
            var version = input.get("format_version", VERSION, input.context().formatVersion());
            var document = new JsonInput(input.value(), input.path(), input.context().withVersion(version));
            var item = document.field("minecraft:item");
            var components = item.objectOrEmpty("components");
            return new ClientItem(item.field("description").get("identifier", STRING),
                    components.get("minecraft:icon", ICONS, Map.of()),
                    components.get("minecraft:display_name", VALUE, null),
                    Boolean.parseBoolean(components.get("minecraft:hand_equipped", VALUE, null)),
                    supports(version, COOLDOWNS) ? components.get("minecraft:cooldown", cooldown, null) : null,
                    supports(version, USE_SETTINGS) ? components.get("minecraft:use_modifiers", useModifiers, null) : null);
        });
    }

    public ClientItem {
        icons = Map.copyOf(icons);
    }

    public BedrockCodecs.Identifier id() { return BedrockCodecs.Identifier.parse(identifier); }

    public String icon() {
        return icons.get("default");
    }

    public static ClientItem read(JsonObject document) {
        return DECODER.decode(document);
    }

    public static Map<String, String> icons(JsonElement component) { return ICONS.decode(component); }

    public static String stringValue(JsonElement component) { return VALUE.decode(component); }
}
