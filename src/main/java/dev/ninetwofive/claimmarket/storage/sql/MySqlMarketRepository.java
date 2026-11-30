package dev.ninetwofive.claimmarket.storage.sql;

import com.zaxxer.hikari.HikariConfig;
import dev.ninetwofive.claimmarket.config.StorageSettings;
import dev.ninetwofive.claimmarket.storage.StorageException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.StringJoiner;
import java.util.logging.Logger;
import org.jetbrains.annotations.NotNull;

/**
 * The market stored in MySQL 8+ or MariaDB 10.5+, so several servers of a network can share one market.
 *
 * <p>Every read-check-write runs with {@code SELECT ... FOR UPDATE} inside a transaction, so two servers
 * buying the same listing at the same moment are serialised by the database and only one succeeds. Uses the
 * MySQL Connector/J driver bundled with Paper and Folia, which also speaks to MariaDB.</p>
 */
public final class MySqlMarketRepository extends AbstractSqlMarketRepository {

    private static final String DRIVER = "com.mysql.cj.jdbc.Driver";
    private static final long KEEPALIVE_MAX_MS = 300_000L;
    private static final long KEEPALIVE_MIN_LIFETIME_MS = 60_000L;

    private final String description;

    /**
     * Connects to a MySQL or MariaDB server.
     *
     * @param mysql  connection settings
     * @param pool   pool settings
     * @param tables the table names
     * @param logger the plugin logger
     * @throws StorageException if the driver is missing or the server is unreachable
     */
    public MySqlMarketRepository(@NotNull StorageSettings.MySql mysql, @NotNull StorageSettings.Pool pool,
                                 @NotNull TableNames tables, @NotNull Logger logger) {
        super(config(mysql, pool), pool.maximumPoolSize(), SqlDialect.MYSQL, tables, logger);
        this.description = "MySQL (" + mysql.host() + ":" + mysql.port() + "/" + mysql.database() + ")";
    }

    @Override
    public @NotNull String describe() {
        return description;
    }

    private static @NotNull HikariConfig config(@NotNull StorageSettings.MySql mysql,
                                                @NotNull StorageSettings.Pool pool) {
        Objects.requireNonNull(mysql, "mysql");
        Objects.requireNonNull(pool, "pool");
        try {
            Class.forName(DRIVER);
        } catch (ClassNotFoundException e) {
            throw new StorageException("The MySQL JDBC driver (" + DRIVER + ") is missing. It ships with Paper "
                    + "and Folia; on other servers add it to the server's libraries.", e);
        }
        long maxLifetimeMs = pool.maxLifetime().toMillis();
        HikariConfig config = new HikariConfig();
        config.setPoolName("ClaimMarket-MySQL");
        config.setDriverClassName(DRIVER);
        config.setJdbcUrl(jdbcUrl(mysql));
        config.setUsername(mysql.username());
        config.setPassword(mysql.password());
        config.setMaximumPoolSize(pool.maximumPoolSize());
        config.setMinimumIdle(Math.min(pool.minimumIdle(), pool.maximumPoolSize()));
        config.setConnectionTimeout(pool.connectionTimeout().toMillis());
        config.setMaxLifetime(maxLifetimeMs);
        if (maxLifetimeMs > KEEPALIVE_MIN_LIFETIME_MS) {
            // Ping idle connections so firewalls and wait_timeout do not silently drop them.
            config.setKeepaliveTime(Math.min(KEEPALIVE_MAX_MS, maxLifetimeMs / 2));
        }
        config.addDataSourceProperty("cachePrepStmts", "true");
        config.addDataSourceProperty("prepStmtCacheSize", "250");
        config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        config.addDataSourceProperty("useServerPrepStmts", "true");
        config.addDataSourceProperty("rewriteBatchedStatements", "true");
        config.addDataSourceProperty("useUnicode", "true");
        config.addDataSourceProperty("tcpKeepAlive", "true");
        return config;
    }

    private static @NotNull String jdbcUrl(@NotNull StorageSettings.MySql mysql) {
        StringBuilder url = new StringBuilder("jdbc:mysql://")
                .append(mysql.host()).append(':').append(mysql.port()).append('/')
                .append(URLEncoder.encode(mysql.database(), StandardCharsets.UTF_8));
        Map<String, String> properties = mysql.properties();
        if (!properties.isEmpty()) {
            StringJoiner query = new StringJoiner("&", "?", "");
            for (Map.Entry<String, String> property : properties.entrySet()) {
                query.add(URLEncoder.encode(property.getKey(), StandardCharsets.UTF_8) + "="
                        + URLEncoder.encode(property.getValue(), StandardCharsets.UTF_8));
            }
            url.append(query);
        }
        return url.toString();
    }
}
