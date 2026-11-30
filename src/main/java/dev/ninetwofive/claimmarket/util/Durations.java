package dev.ninetwofive.claimmarket.util;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * Parses and formats the short duration syntax used in {@code config.yml} and commands: a number followed
 * by a unit, optionally repeated, such as {@code 30s}, {@code 15m}, {@code 12h}, {@code 2d}, {@code 1w} or
 * {@code 1d12h}. A bare {@code 0} means zero.
 */
public final class Durations {

    private static final Pattern PART = Pattern.compile("(\\d{1,9})\\s*([smhdw])");
    private static final Pattern WHOLE = Pattern.compile("(?:\\d{1,9}\\s*[smhdw]\\s*)+");

    private Durations() {
    }

    /**
     * Parses a duration.
     *
     * @param input text such as {@code 1d12h}; case and spaces between parts are ignored
     * @return the duration
     * @throws IllegalArgumentException if the text is not a valid duration
     */
    public static @NotNull Duration parse(@NotNull String input) {
        Objects.requireNonNull(input, "input");
        String text = input.trim().toLowerCase(Locale.ROOT);
        if (text.equals("0")) {
            return Duration.ZERO;
        }
        if (!WHOLE.matcher(text).matches()) {
            throw new IllegalArgumentException("'" + input + "' is not a duration such as 30s, 15m, 12h, 2d or 1w");
        }
        Duration total = Duration.ZERO;
        Matcher matcher = PART.matcher(text);
        while (matcher.find()) {
            long amount = Long.parseLong(matcher.group(1));
            Duration part = switch (matcher.group(2).charAt(0)) {
                case 's' -> Duration.ofSeconds(amount);
                case 'm' -> Duration.ofMinutes(amount);
                case 'h' -> Duration.ofHours(amount);
                case 'd' -> Duration.ofDays(amount);
                case 'w' -> Duration.ofDays(amount * 7L);
                default -> throw new IllegalStateException("unreachable unit " + matcher.group(2));
            };
            total = total.plus(part);
        }
        return total;
    }

    /**
     * Formats a duration in the same short syntax, largest units first, for example {@code 1d 12h}.
     * Zero and negative durations format as {@code 0s}; sub-second parts are dropped.
     *
     * @param duration the duration
     * @return the formatted text
     */
    public static @NotNull String format(@NotNull Duration duration) {
        Objects.requireNonNull(duration, "duration");
        long seconds = Math.max(0L, duration.getSeconds());
        if (seconds == 0L) {
            return "0s";
        }
        StringBuilder out = new StringBuilder();
        seconds = append(out, seconds, 86_400L, 'd');
        seconds = append(out, seconds, 3_600L, 'h');
        seconds = append(out, seconds, 60L, 'm');
        append(out, seconds, 1L, 's');
        return out.toString();
    }

    private static long append(@NotNull StringBuilder out, long seconds, long unitSeconds, char unit) {
        long amount = seconds / unitSeconds;
        if (amount > 0) {
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(amount).append(unit);
        }
        return seconds - amount * unitSeconds;
    }
}
