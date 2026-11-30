package dev.ninetwofive.claimmarket.gui;

import dev.ninetwofive.claimmarket.scheduler.TaskScheduler;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.NotNull;

/**
 * Asks a player to type something in chat, such as a price or a search, and hands the answer back on the
 * player's own thread. The answer is never shown in public chat. Typing {@code cancel} or waiting
 * longer than a minute abandons the prompt.
 */
public final class ChatPrompts implements Listener {

    private static final long TIMEOUT_NANOS = 60_000_000_000L;
    private static final int MAX_INPUT = 64;

    private final TaskScheduler scheduler;
    private final Map<UUID, Prompt> pending = new ConcurrentHashMap<>();

    /**
     * Creates the prompt registry.
     *
     * @param scheduler the plugin scheduler
     */
    public ChatPrompts(@NotNull TaskScheduler scheduler) {
        this.scheduler = Objects.requireNonNull(scheduler, "scheduler");
    }

    private record Prompt(@NotNull Consumer<String> onInput, @NotNull Runnable onCancel, long deadline) {
    }

    /**
     * Waits for the player's next chat line. Replaces any prompt they already had, cancelling it.
     *
     * @param player   the player
     * @param onInput  receives the trimmed text, at most 64 characters, on the player's thread
     * @param onCancel runs on the player's thread if they type {@code cancel}
     */
    public void ask(@NotNull Player player, @NotNull Consumer<String> onInput, @NotNull Runnable onCancel) {
        Objects.requireNonNull(player, "player");
        Prompt replaced = pending.put(player.getUniqueId(),
                new Prompt(Objects.requireNonNull(onInput, "onInput"), Objects.requireNonNull(onCancel, "onCancel"),
                        System.nanoTime() + TIMEOUT_NANOS));
        if (replaced != null) {
            scheduler.runAtEntity(player, replaced.onCancel(), null);
        }
    }

    /**
     * Captures the answer to a pending prompt before any chat plugin sees it.
     *
     * @param event the chat event
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(@NotNull AsyncChatEvent event) {
        Player player = event.getPlayer();
        Prompt prompt = pending.remove(player.getUniqueId());
        if (prompt == null) {
            return;
        }
        if (System.nanoTime() - prompt.deadline() > 0) {
            // Too old: the player has moved on, so this is an ordinary chat message.
            return;
        }
        event.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(event.message()).strip();
        if (text.length() > MAX_INPUT) {
            text = text.substring(0, MAX_INPUT);
        }
        String answer = text;
        if (answer.equalsIgnoreCase("cancel")) {
            scheduler.runAtEntity(player, prompt.onCancel(), null);
        } else {
            scheduler.runAtEntity(player, () -> prompt.onInput().accept(answer), null);
        }
    }

    /**
     * Drops a leaving player's prompt.
     *
     * @param event the quit event
     */
    @EventHandler
    public void onQuit(@NotNull PlayerQuitEvent event) {
        pending.remove(event.getPlayer().getUniqueId());
    }
}
