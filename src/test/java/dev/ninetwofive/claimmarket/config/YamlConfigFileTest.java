package dev.ninetwofive.claimmarket.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A server owner's edited file keeps its values and comments, and gets back any option it is missing.
 */
class YamlConfigFileTest {

    @TempDir
    Path folder;

    @Test
    void bundledFilesAreVersioned() throws Exception {
        for (String name : new String[] {"config.yml", "messages.yml"}) {
            YamlDocument doc = MarketSettingsTest.bundled(name);
            assertEquals(1, doc.getInt(YamlConfigFile.VERSION_KEY), name);
        }
    }

    @Test
    void missingKeysAreRestoredAndEditsKept() throws Exception {
        Path file = folder.resolve("config.yml");
        Files.writeString(file, """
                # my own comment
                config-version: 1
                auction-house:
                  sales-tax-percent: 7
                """);
        YamlDocument doc = YamlConfigFile.load(file, bundledBytes("config.yml"), "config.yml");
        String saved = Files.readString(file);
        assertTrue(saved.contains("# my own comment"), saved);
        assertTrue(saved.contains("sales-tax-percent: 7"), saved);
        assertTrue(saved.contains("max-quantity: 4096"), saved);
        assertEquals(7, doc.getInt("auction-house.sales-tax-percent"));
        assertFalse(YamlConfigFile.addMissingDefaults(doc), "a second merge changes nothing");
    }

    @Test
    void missingFileIsCreatedFromTheBundledCopy() throws Exception {
        Path file = folder.resolve("sub").resolve("messages.yml");
        byte[] bundled = bundledBytes("messages.yml");
        YamlConfigFile.load(file, bundled, "messages.yml");
        assertEquals(new String(bundled, StandardCharsets.UTF_8), Files.readString(file));
    }

    @Test
    void loadingLeavesNoOpenHandle() throws Exception {
        Path file = folder.resolve("config.yml");
        YamlConfigFile.load(file, bundledBytes("config.yml"), "config.yml");
        YamlConfigFile.load(file, bundledBytes("config.yml"), "config.yml");
        // On Windows an open handle makes this delete fail, as BoostedYAML's File-based loader did.
        Files.delete(file);
        assertFalse(Files.exists(file));
    }

    private static byte[] bundledBytes(String name) throws Exception {
        try (InputStream in = YamlConfigFileTest.class.getResourceAsStream("/" + name)) {
            return in.readAllBytes();
        }
    }
}
