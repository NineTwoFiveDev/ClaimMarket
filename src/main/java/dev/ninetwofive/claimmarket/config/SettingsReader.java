package dev.ninetwofive.claimmarket.config;

import dev.ninetwofive.claimmarket.util.Durations;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.logging.Logger;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Typed, validating reads from a BoostedYAML section. Invalid values never throw: they are replaced with
 * the default or clamped into range, and a warning naming the key is logged so server owners can fix it.
 */
final class SettingsReader {

    private final Section root;
    private final Logger logger;
    private final String fileName;
    private final MaterialInfo materials;

    SettingsReader(@NotNull Section root, @NotNull Logger logger, @NotNull String fileName,
                   @NotNull MaterialInfo materials) {
        this.root = Objects.requireNonNull(root, "root");
        this.logger = Objects.requireNonNull(logger, "logger");
        this.fileName = Objects.requireNonNull(fileName, "fileName");
        this.materials = Objects.requireNonNull(materials, "materials");
    }

    /**
     * Returns a reader for a child section, sharing this reader's logger. Routes read through it are
     * reported with the full path.
     */
    @NotNull SettingsReader section(@NotNull String route) {
        Section child = root.getSection(route);
        if (child == null) {
            warn(route, "section is missing, using defaults");
            child = root.createSection(route);
        }
        return new SettingsReader(child, logger, fileName, materials);
    }

    /** Returns the keys directly below a route, in file order. */
    @NotNull List<String> childKeys(@NotNull String route) {
        Optional<Section> section = optionalSection(route);
        if (section.isEmpty()) {
            return List.of();
        }
        return List.copyOf(section.get().getRoutesAsStrings(false));
    }

    boolean bool(@NotNull String route, boolean def) {
        return root.getBoolean(route, def);
    }

    @NotNull String string(@NotNull String route, @NotNull String def) {
        String value = root.getString(route, def);
        return value == null ? def : value;
    }

    int intBetween(@NotNull String route, int def, int min, int max) {
        int value = root.getInt(route, def);
        if (value < min || value > max) {
            int clamped = Math.clamp(value, min, max);
            warn(route, value + " is outside " + min + "-" + max + ", using " + clamped);
            return clamped;
        }
        return value;
    }

    /**
     * Reads a non-negative decimal amount of money or a percentage exactly, without going through
     * {@code double}, so {@code 0.1} stays {@code 0.1}.
     */
    @NotNull BigDecimal decimalBetween(@NotNull String route, @NotNull BigDecimal def,
                                       @NotNull BigDecimal min, @NotNull BigDecimal max) {
        Object raw = root.get(route);
        if (raw == null || raw instanceof Section) {
            return def;
        }
        BigDecimal value;
        try {
            value = new BigDecimal(String.valueOf(raw).trim());
        } catch (NumberFormatException e) {
            warn(route, "'" + raw + "' is not a number, using " + def.toPlainString());
            return def;
        }
        if (value.compareTo(min) < 0 || value.compareTo(max) > 0) {
            BigDecimal clamped = value.max(min).min(max);
            warn(route, value.toPlainString() + " is outside " + min.toPlainString() + "-" + max.toPlainString()
                    + ", using " + clamped.toPlainString());
            return clamped;
        }
        return value;
    }

    /** Reads a percentage from 0 to 100. */
    @NotNull BigDecimal percent(@NotNull String route, @NotNull BigDecimal def) {
        return decimalBetween(route, def, BigDecimal.ZERO, BigDecimal.valueOf(100));
    }

    /** Reads a duration such as {@code 12h} or {@code 1d12h}, at least {@code min}. */
    @NotNull Duration duration(@NotNull String route, @NotNull Duration def, @NotNull Duration min) {
        Object raw = root.get(route);
        if (raw == null || raw instanceof Section) {
            return def;
        }
        Duration value;
        try {
            value = Durations.parse(String.valueOf(raw));
        } catch (IllegalArgumentException e) {
            warn(route, e.getMessage() + ", using " + Durations.format(def));
            return def;
        }
        if (value.compareTo(min) < 0) {
            warn(route, Durations.format(value) + " is below the minimum of " + Durations.format(min)
                    + ", using " + Durations.format(min));
            return min;
        }
        return value;
    }

    /**
     * Reads a list of durations, skipping invalid or too-short entries. Falls back to {@code def} if no
     * entry is usable. File order is kept, so the first entry can be the default choice.
     */
    @NotNull List<Duration> durationList(@NotNull String route, @NotNull List<Duration> def, @NotNull Duration min) {
        List<String> raw = root.getStringList(route, List.of());
        List<Duration> result = new ArrayList<>();
        for (String entry : raw) {
            try {
                Duration value = Durations.parse(entry);
                if (value.compareTo(min) < 0) {
                    warn(route, Durations.format(value) + " is below the minimum of " + Durations.format(min)
                            + ", skipping it");
                } else if (!result.contains(value)) {
                    result.add(value);
                }
            } catch (IllegalArgumentException e) {
                warn(route, e.getMessage() + ", skipping it");
            }
        }
        if (result.isEmpty()) {
            if (!raw.isEmpty() || root.contains(route)) {
                warn(route, "has no usable durations, using the defaults");
            }
            return List.copyOf(def);
        }
        return List.copyOf(result);
    }

    @NotNull List<String> stringList(@NotNull String route, @NotNull List<String> def) {
        List<String> value = root.getStringList(route, def);
        return value == null ? List.copyOf(def) : List.copyOf(value);
    }

    /** Reads every direct child of a section as a string, preserving file order. */
    @NotNull Map<String, String> stringMap(@NotNull String route) {
        Optional<Section> section = optionalSection(route);
        if (section.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (String key : section.get().getRoutesAsStrings(false)) {
            Object raw = section.get().get(key);
            if (raw != null && !(raw instanceof Section)) {
                result.put(key, String.valueOf(raw));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    @NotNull Material material(@NotNull String route, @NotNull Material def) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        Material material = parseItemMaterial(raw);
        if (material == null) {
            warn(route, "'" + raw + "' is not a valid item material, using " + def.name());
            return def;
        }
        return material;
    }

    /** Reads a list of item materials, skipping unknown names with a warning. */
    @NotNull Set<Material> materialSet(@NotNull String route) {
        Set<Material> result = EnumSet.noneOf(Material.class);
        for (String raw : root.getStringList(route, List.of())) {
            Material material = parseItemMaterial(raw);
            if (material == null) {
                warn(route, "'" + raw + "' is not a valid item material, skipping it");
            } else {
                result.add(material);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Reads a Minecraft sound key such as {@code entity.experience_orb.pickup}. Blank means no sound.
     *
     * @return the key, or {@code null} for no sound
     */
    @Nullable Key soundKey(@NotNull String route, @Nullable String def) {
        String raw = root.getString(route, def);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Key.key(raw.trim().toLowerCase(Locale.ROOT));
        } catch (InvalidKeyException e) {
            warn(route, "'" + raw + "' is not a sound key such as block.note_block.bass, playing no sound");
            return null;
        }
    }

    @NotNull Locale locale(@NotNull String route, @NotNull Locale def) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        Locale locale = Locale.forLanguageTag(raw.trim());
        if (locale.getLanguage().isEmpty()) {
            warn(route, "'" + raw + "' is not a language tag such as en-US, using " + def.toLanguageTag());
            return def;
        }
        return locale;
    }

    /** Reads an enum by its config spelling (case-insensitive, dashes or underscores). */
    <E extends Enum<E>> @NotNull E enumValue(@NotNull String route, @NotNull E def,
                                             @NotNull Function<String, E> parser) {
        String raw = root.getString(route);
        if (raw == null || raw.isBlank()) {
            return def;
        }
        try {
            return parser.apply(raw.trim().replace('-', '_').toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            List<String> allowed = new ArrayList<>();
            for (E constant : def.getDeclaringClass().getEnumConstants()) {
                allowed.add(constant.name().toLowerCase(Locale.ROOT));
            }
            warn(route, "'" + raw + "' is not one of " + allowed + ", using " + def.name().toLowerCase(Locale.ROOT));
            return def;
        }
    }

    /**
     * Returns a child section, falling back to the bundled defaults when the server's file lacks it, the
     * same way single values do.
     */
    private @NotNull Optional<Section> optionalSection(@NotNull String route) {
        Optional<Section> own = root.getOptionalSection(route);
        if (own.isPresent()) {
            return own;
        }
        Section defaults = root.getDefaults();
        return defaults == null ? Optional.empty() : defaults.getOptionalSection(route);
    }

    /** Logs a problem with a value, naming the file and the full route. */
    void warn(@NotNull String route, @NotNull String problem) {
        String prefix = root.isRoot() ? "" : root.getRouteAsString() + ".";
        logger.warning(() -> fileName + " -> " + prefix + route + ": " + problem);
    }

    private @Nullable Material parseItemMaterial(@NotNull String raw) {
        Material material = Material.matchMaterial(raw.trim());
        if (material == null || !materials.isItem(material)) {
            return null;
        }
        return material;
    }
}
