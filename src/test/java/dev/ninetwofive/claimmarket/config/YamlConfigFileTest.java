package dev.ninetwofive.claimmarket.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import java.io.InputStream;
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
        YamlDocument doc;
        try (InputStream defaults = getClass().getResourceAsStream("/config.yml")) {
            doc = YamlDocument.create(file.toFile(), defaults,
                    GeneralSettings.builder().setUseDefaults(true).build(),
                    LoaderSettings.builder().setAutoUpdate(true).build(),
                    DumperSettings.DEFAULT,
                    YamlConfigFile.updaterSettings("config.yml"));
        }
        assertTrue(YamlConfigFile.addMissingDefaults(doc));
        doc.save();
        String saved = Files.readString(file);
        assertTrue(saved.contains("# my own comment"), saved);
        assertTrue(saved.contains("sales-tax-percent: 7"), saved);
        assertTrue(saved.contains("max-quantity: 4096"), saved);
        assertFalse(YamlConfigFile.addMissingDefaults(doc), "a second merge changes nothing");
    }
}
