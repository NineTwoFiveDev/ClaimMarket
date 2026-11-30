package dev.ninetwofive.claimmarket.storage;

import dev.ninetwofive.claimmarket.config.StorageSettings;
import dev.ninetwofive.claimmarket.storage.sql.MySqlMarketRepository;
import dev.ninetwofive.claimmarket.storage.sql.TableNames;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.time.Duration;
import java.util.Map;
import java.util.logging.Logger;
import org.junit.jupiter.api.condition.EnabledIf;

/**
 * Runs the repository contract against a real MySQL or MariaDB server. Set
 * {@code CLAIMMARKET_TEST_MYSQL=host:port:database:user:password} to enable it; the tables use the prefix
 * {@code cmktest_} and are dropped before each test.
 */
@EnabledIf("configured")
class MySqlMarketRepositoryTest extends MarketRepositoryContract {

    private static final String PREFIX = "cmktest_";
    private static final String[] TABLES = {"listings", "buy_orders", "bin_entries", "transactions", "payouts",
            "notices", "schema_version"};

    static boolean configured() {
        String value = System.getenv("CLAIMMARKET_TEST_MYSQL");
        return value != null && value.split(":", -1).length == 5;
    }

    private static String[] parts() {
        return System.getenv("CLAIMMARKET_TEST_MYSQL").split(":", -1);
    }

    @Override
    protected MarketRepository open() throws Exception {
        String[] p = parts();
        String url = "jdbc:mysql://" + p[0] + ":" + p[1] + "/" + p[2] + "?useSSL=false&allowPublicKeyRetrieval=true";
        try (Connection connection = DriverManager.getConnection(url, p[3], p[4]);
             Statement statement = connection.createStatement()) {
            for (String table : TABLES) {
                statement.execute("DROP TABLE IF EXISTS " + PREFIX + table);
            }
        }
        StorageSettings.MySql mysql = new StorageSettings.MySql(p[0], Integer.parseInt(p[1]), p[2], p[3], p[4],
                Map.of("useSSL", "false", "allowPublicKeyRetrieval", "true"));
        StorageSettings.Pool pool = new StorageSettings.Pool(8, 1, Duration.ofSeconds(10), Duration.ofMinutes(30));
        return new MySqlMarketRepository(mysql, pool, new TableNames(PREFIX), Logger.getLogger("ClaimMarketTest"));
    }
}
