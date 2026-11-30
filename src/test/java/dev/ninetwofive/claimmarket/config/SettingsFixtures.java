package dev.ninetwofive.claimmarket.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;

/** Builds settings for tests from the bundled config.yml with some keys overridden. */
public final class SettingsFixtures {

    private SettingsFixtures() {
    }

    /**
     * Parses YAML on top of the bundled config.yml defaults.
     *
     * @param overrides YAML whose keys replace the bundled values
     * @return the settings
     * @throws Exception if the YAML cannot be read
     */
    public static MarketSettings parse(String overrides) throws Exception {
        try (InputStream defaults = SettingsFixtures.class.getResourceAsStream("/config.yml")) {
            YamlDocument doc = YamlDocument.create(
                    new ByteArrayInputStream(overrides.getBytes(StandardCharsets.UTF_8)), defaults,
                    GeneralSettings.builder().setUseDefaults(true).build(), LoaderSettings.DEFAULT,
                    DumperSettings.DEFAULT, UpdaterSettings.DEFAULT);
            Logger logger = Logger.getAnonymousLogger();
            logger.setUseParentHandlers(false);
            return MarketSettings.from(doc, logger, TestMaterials.INSTANCE);
        }
    }
}
