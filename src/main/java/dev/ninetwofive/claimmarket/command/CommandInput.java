package dev.ninetwofive.claimmarket.command;

import dev.ninetwofive.claimmarket.config.MessageService;
import dev.ninetwofive.claimmarket.model.Money;
import dev.ninetwofive.claimmarket.util.Durations;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Collectors;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.command.CommandSender;
import org.jetbrains.annotations.NotNull;

/**
 * Parses command arguments and reports bad input to the sender.
 */
final class CommandInput {

    private CommandInput() {
    }

    /**
     * Parses a money amount such as {@code 250}, {@code 1.5k} or {@code 2m}.
     *
     * @param messages      the messages
     * @param sender        who typed it
     * @param raw           the argument
     * @param decimalPlaces the economy's decimal places
     * @return the amount, or empty after telling the sender it is invalid
     */
    static @NotNull Optional<BigDecimal> money(@NotNull MessageService messages, @NotNull CommandSender sender,
                                               @NotNull String raw, int decimalPlaces) {
        Optional<BigDecimal> parsed = Money.parse(raw, decimalPlaces);
        if (parsed.isEmpty()) {
            messages.send(sender, "general.invalid-number", Placeholder.unparsed("input", raw));
        }
        return parsed;
    }

    /**
     * Parses a whole number of at least 1.
     *
     * @param messages the messages
     * @param sender   who typed it
     * @param raw      the argument
     * @return the number, or empty after telling the sender it is invalid
     */
    static @NotNull Optional<Integer> positiveInt(@NotNull MessageService messages, @NotNull CommandSender sender,
                                                  @NotNull String raw) {
        try {
            int value = Integer.parseInt(raw.replace(",", "").replace("_", ""));
            if (value >= 1) {
                return Optional.of(value);
            }
        } catch (NumberFormatException ignored) {
            // Reported below.
        }
        messages.send(sender, "general.invalid-number", Placeholder.unparsed("input", raw));
        return Optional.empty();
    }

    /**
     * Parses a duration that must be one of the configured choices.
     *
     * @param messages the messages
     * @param sender   who typed it
     * @param raw      the argument, such as {@code 1d}
     * @param allowed  the configured durations
     * @return the duration, or empty after telling the sender which ones they can use
     */
    static @NotNull Optional<Duration> duration(@NotNull MessageService messages, @NotNull CommandSender sender,
                                                @NotNull String raw, @NotNull List<Duration> allowed) {
        Duration parsed;
        try {
            parsed = Durations.parse(raw);
        } catch (IllegalArgumentException e) {
            messages.send(sender, "general.invalid-duration", Placeholder.unparsed("input", raw));
            return Optional.empty();
        }
        if (!allowed.contains(parsed)) {
            messages.send(sender, "general.duration-not-allowed",
                    Placeholder.unparsed("durations", formatAll(allowed)));
            return Optional.empty();
        }
        return Optional.of(parsed);
    }

    /**
     * Returns the configured durations as typed, for tab completion and messages.
     *
     * @param durations the durations
     * @return for example {@code 12h, 1d, 7d}
     */
    static @NotNull String formatAll(@NotNull List<Duration> durations) {
        return durations.stream().map(Durations::format).collect(Collectors.joining(", "));
    }

    /**
     * Returns the choices that start with what has been typed, ignoring case.
     *
     * @param choices all choices
     * @param typed   the partial argument
     * @return the matching choices
     */
    static @NotNull List<String> matching(@NotNull List<String> choices, @NotNull String typed) {
        String lower = typed.toLowerCase(Locale.ROOT);
        return choices.stream().filter(choice -> choice.toLowerCase(Locale.ROOT).startsWith(lower)).toList();
    }
}
