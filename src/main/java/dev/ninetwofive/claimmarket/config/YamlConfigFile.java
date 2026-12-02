package dev.ninetwofive.claimmarket.config;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.dvs.versioning.BasicVersioning;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import dev.dejvokep.boostedyaml.updater.Updater;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import org.bukkit.plugin.Plugin;
import org.jetbrains.annotations.NotNull;

/**
 * Loads a comment-preserving YAML file from the plugin folder with BoostedYAML.
 *
 * <p>The bundled copy inside the JAR is the source of defaults. When the bundled file has a higher
 * {@code config-version} than the one on disk, new keys and comments are merged in while the server
 * owner's values are kept, and the file is saved. Missing keys always fall back to the bundled value at
 * read time, so a partially deleted file never breaks the plugin.</p>
 *
 * <p>The file is read into memory with a stream that is closed straight away, and the document is parsed
 * from those bytes. BoostedYAML's {@code YamlDocument.create(File, ...)} opens a {@code FileInputStream}
 * that it never closes; on Windows that open handle locks the file, so it cannot be deleted, renamed or
 * replaced (for example by an editor, a sync client such as OneDrive, or a test's temporary folder) until
 * the stream happens to be garbage collected. As a result the returned document is not tied to a file:
 * save it with {@link YamlDocument#save(java.io.File)}.</p>
 */
public final class YamlConfigFile {

    /** The key in every ClaimMarket YAML file that tracks its schema version for the auto-updater. */
    public static final String VERSION_KEY = "config-version";

    /**
     * Keys renamed between versions, per file: target version, then old route to new route. The updater
     * moves the server owner's value to the new key when it upgrades a file past that version, so a rename
     * never resets a setting. Empty until the first rename ships.
     */
    static final Map<String, Map<String, Map<String, String>>> RELOCATIONS = Map.of();

    private YamlConfigFile() {
    }

    private static final GeneralSettings GENERAL_SETTINGS = GeneralSettings.builder().setUseDefaults(true).build();

    /**
     * Adds options that the bundled file has and the server's file lacks, keeping every existing value and
     * comment. The versioned update only runs when {@code config-version} goes up, so without this a key
     * that a server owner deleted by mistake would stay missing until the next version bump.
     *
     * @param document a document loaded with its bundled defaults
     * @return {@code true} if anything was added and the file should be saved
     * @throws IOException if the merge fails
     */
    static boolean addMissingDefaults(@NotNull YamlDocument document) throws IOException {
        YamlDocument defaults = document.getDefaults();
        if (defaults == null) {
            return false;
        }
        String before = document.dump();
        Updater.update(document, defaults, UpdaterSettings.builder().setKeepAll(true).build(), GENERAL_SETTINGS);
        return !before.equals(document.dump());
    }

    /**
     * Returns the updater settings for a file, with its key relocations.
     *
     * @param fileName the file name
     * @return the settings
     */
    static @NotNull UpdaterSettings updaterSettings(@NotNull String fileName) {
        return UpdaterSettings.builder()
                .setVersioning(new BasicVersioning(VERSION_KEY))
                .setKeepAll(true)
                .addRelocations(RELOCATIONS.getOrDefault(fileName, Map.of()), '.')
                .build();
    }

    /**
     * Loads (creating if absent) and updates a YAML file from the plugin's data folder.
     *
     * <p>This performs blocking file I/O. Call it on enable or from an async task.</p>
     *
     * @param plugin   the owning plugin, whose JAR contains the default file
     * @param fileName the resource and file name, for example {@code config.yml}
     * @return the loaded document
     * @throws ConfigException if the bundled resource is missing or the file cannot be read or written
     */
    public static @NotNull YamlDocument load(@NotNull Plugin plugin, @NotNull String fileName) {
        Objects.requireNonNull(plugin, "plugin");
        Objects.requireNonNull(fileName, "fileName");
        byte[] defaults;
        try (InputStream in = plugin.getResource(fileName)) {
            if (in == null) {
                throw new IOException("Bundled resource " + fileName + " is missing from the plugin JAR");
            }
            defaults = in.readAllBytes();
        } catch (IOException e) {
            throw new ConfigException("Could not load " + fileName + ": " + e.getMessage(), e);
        }
        return load(plugin.getDataFolder().toPath().resolve(fileName), defaults, fileName);
    }

    /**
     * Loads (creating if absent) and updates a YAML file against bundled defaults, saving it only when the
     * update or the missing-key merge changed something. No file handle stays open afterwards.
     *
     * @param file     the file on disk
     * @param defaults the bundled file's bytes
     * @param fileName the file name, used to pick its key relocations and in error messages
     * @return the loaded document
     * @throws ConfigException if the file cannot be read, parsed or written
     */
    static @NotNull YamlDocument load(@NotNull Path file, byte @NotNull [] defaults, @NotNull String fileName) {
        try {
            if (Files.notExists(file)) {
                Path parent = file.getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
                Files.write(file, defaults);
            }
            byte[] current = Files.readAllBytes(file);
            YamlDocument document = YamlDocument.create(
                    new ByteArrayInputStream(current),
                    new ByteArrayInputStream(defaults),
                    GENERAL_SETTINGS,
                    LoaderSettings.builder().setAutoUpdate(false).build(),
                    DumperSettings.DEFAULT,
                    updaterSettings(fileName));
            String before = document.dump();
            document.update();
            addMissingDefaults(document);
            if (!before.equals(document.dump())) {
                document.save(file.toFile());
            }
            return document;
        } catch (IOException | RuntimeException e) {
            throw new ConfigException("Could not load " + fileName + ": " + e.getMessage(), e);
        }
    }
}
