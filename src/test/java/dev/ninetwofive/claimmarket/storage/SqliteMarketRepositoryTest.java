package dev.ninetwofive.claimmarket.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.ninetwofive.claimmarket.storage.sql.SqliteMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.TableNames;
import java.nio.file.Path;
import java.util.logging.Logger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteMarketRepositoryTest extends MarketRepositoryContract {

    @TempDir
    Path folder;

    @Override
    protected MarketRepository open() {
        return new SqliteMarketRepository(folder.resolve("market.db"), new TableNames("claimmarket_"),
                Logger.getLogger("ClaimMarketTest"));
    }

    @Test
    void sqliteFileMustStayInsideThePluginFolder() {
        assertEquals(folder.toAbsolutePath().resolve("data.db"),
                MarketRepositories.resolveSqliteFile(folder, "data.db"));
        assertThrows(StorageException.class, () -> MarketRepositories.resolveSqliteFile(folder, "../escape.db"));
        assertThrows(StorageException.class, () -> MarketRepositories.resolveSqliteFile(folder, "."));
    }
}
