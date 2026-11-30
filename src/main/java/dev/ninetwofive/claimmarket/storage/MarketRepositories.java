package dev.ninetwofive.claimmarket.storage;

import dev.ninetwofive.claimmarket.config.StorageSettings;
import dev.ninetwofive.claimmarket.storage.sql.MySqlMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.SqliteMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.TableNames;
import java.nio.file.Path;
import java.util.Objects;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the {@link MarketRepository} selected by {@code storage.type} in config.yml.
 */
public final class MarketRepositories {

    private MarketRepositories() {
    }

    /**
     * Opens the configured repository. This connects immediately but does not create tables; call
     * {@link MarketRepository#initialize()} next.
     *
     * @param storage    the storage settings
     * @param dataFolder the plugin's data folder, where the SQLite file lives
     * @param logger     the plugin logger
     * @return the repository
     * @throws StorageException if the database cannot be opened
     */
    public static @NotNull MarketRepository create(@NotNull StorageSettings storage, @NotNull Path dataFolder,
                                                   @NotNull Logger logger) {
        Objects.requireNonNull(storage, "storage");
        Objects.requireNonNull(dataFolder, "dataFolder");
        Objects.requireNonNull(logger, "logger");
        TableNames tables;
        try {
            tables = new TableNames(storage.tablePrefix());
        } catch (IllegalArgumentException e) {
            throw new StorageException("config.yml -> storage.table-prefix: " + e.getMessage(), e);
        }
        return switch (storage.type()) {
            case SQLITE -> new SqliteMarketRepository(resolveSqliteFile(dataFolder, storage.sqliteFile()), tables,
                    logger);
            case MYSQL, MARIADB -> new MySqlMarketRepository(storage.mysql(), storage.pool(), tables, logger);
        };
    }

    /**
     * Resolves the SQLite file inside the data folder, refusing paths that escape it.
     *
     * @param dataFolder the plugin folder
     * @param fileName   the configured file name
     * @return the absolute file path
     * @throws StorageException if the name points outside the plugin folder
     */
    static @NotNull Path resolveSqliteFile(@NotNull Path dataFolder, @NotNull String fileName) {
        Path base = dataFolder.toAbsolutePath().normalize();
        Path file = base.resolve(fileName.isBlank() ? "market.db" : fileName).normalize();
        if (!file.startsWith(base) || file.equals(base)) {
            throw new StorageException("config.yml -> storage.sqlite.file must be a file inside the plugin folder: "
                    + fileName);
        }
        return file;
    }
}
