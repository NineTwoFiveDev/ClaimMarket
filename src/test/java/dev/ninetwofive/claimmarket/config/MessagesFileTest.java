package dev.ninetwofive.claimmarket.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

/**
 * Checks the bundled messages.yml: every message is valid MiniMessage without legacy colour codes, and every
 * key the code refers to exists, so players never see a raw key.
 */
class MessagesFileTest {

    private static final Pattern KEY_LITERAL = Pattern.compile(
            "\"((?:general|auction|orders|bin|notifications|claimme|admin|gui)\\.[a-z0-9.\\-]+)\"");
    private static final Pattern LEGACY = Pattern.compile("[&§][0-9a-fk-or]", Pattern.CASE_INSENSITIVE);

    @Test
    void everyMessageIsCleanMiniMessage() throws Exception {
        YamlDocument messages = MarketSettingsTest.bundled("messages.yml");
        MiniMessage parser = MiniMessage.miniMessage();
        List<String> problems = new ArrayList<>();
        int checked = 0;
        for (String route : messages.getRoutesAsStrings(true)) {
            List<String> texts = messages.isString(route) ? List.of(messages.getString(route))
                    : messages.isList(route) ? messages.getStringList(route) : List.of();
            for (String text : texts) {
                checked++;
                if (LEGACY.matcher(text).find()) {
                    problems.add(route + ": legacy colour code");
                }
                try {
                    parser.deserialize(text);
                } catch (RuntimeException e) {
                    problems.add(route + ": " + e.getMessage());
                }
            }
        }
        assertEquals(List.of(), problems);
        assertTrue(checked > 100, "expected many messages, found " + checked);
    }

    @Test
    void prefixRendersAndBlankMessagesAreSkipped() throws Exception {
        MessageService service = new MessageService(MarketSettingsTest.bundled("messages.yml"), Logger.getAnonymousLogger());
        String plain = PlainTextComponentSerializer.plainText().serialize(service.component("admin.reloaded"));
        assertEquals("[Market] Reloaded config.yml and messages.yml.", plain);
        assertEquals(6, service.lines("gui.auction-house.listing-lore").size());
    }

    @Test
    void everyReferencedKeyExists() throws Exception {
        YamlDocument messages = MarketSettingsTest.bundled("messages.yml");
        Set<String> referenced = new TreeSet<>();
        try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
            for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                // Settings classes read config.yml keys, which share section names with messages.yml.
                if (file.getParent().endsWith("config")) {
                    continue;
                }
                Matcher matcher = KEY_LITERAL.matcher(Files.readString(file));
                while (matcher.find()) {
                    // A literal ending in a dot is a prefix completed at run time, such as gui.sort.<name>.
                    if (!matcher.group(1).endsWith(".")) {
                        referenced.add(matcher.group(1));
                    }
                }
            }
        }
        for (String category : List.of("all", "blocks", "tools", "combat", "food", "potions", "enchanting",
                "redstone", "misc")) {
            referenced.add("gui.categories." + category);
        }
        for (String sort : List.of("newest", "oldest", "price-low", "price-high", "ending-soon")) {
            referenced.add("gui.sort." + sort);
        }
        List<String> missing = new ArrayList<>();
        for (String key : referenced) {
            if (!messages.contains(key) || messages.isSection(key)) {
                missing.add(key);
            }
        }
        assertEquals(List.of(), missing);
    }
}
