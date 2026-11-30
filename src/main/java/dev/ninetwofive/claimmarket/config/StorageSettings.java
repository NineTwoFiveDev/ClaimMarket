package dev.ninetwofive.claimmarket.config;

import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * The {@code storage} section of {@code config.yml}. Only read on startup: changing it needs a restart.
 *
 * @param type        which database to use
 * @param tablePrefix prefix for every table name; letters, digits and underscores only
 * @param sqliteFile  SQLite file name inside the plugin folder
 * @param mysql       MySQL/MariaDB connection settings
 * @param pool        connection pool settings
 */
public record StorageSettings(@NotNull StorageType type, @NotNull String tablePrefix, @NotNull String sqliteFile,
                              @NotNull MySql mysql, @NotNull Pool pool) {

    private static final Pattern TABLE_PREFIX = Pattern.compile("[A-Za-z0-9_]{0,32}");
    private static final Pattern SQLITE_FILE = Pattern.compile("[A-Za-z0-9_.\\-]{1,64}");
    private static final String DEFAULT_PREFIX = "claimmarket_";
    private static final String DEFAULT_SQLITE_FILE = "market.db";

    /** Validates the record components. */
    public StorageSettings {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(tablePrefix, "tablePrefix");
        Objects.requireNonNull(sqliteFile, "sqliteFile");
        Objects.requireNonNull(mysql, "mysql");
        Objects.requireNonNull(pool, "pool");
        if (!TABLE_PREFIX.matcher(tablePrefix).matches()) {
            throw new IllegalArgumentException("Invalid table prefix: " + tablePrefix);
        }
    }

    /** The supported databases. */
    public enum StorageType {
        /** A local SQLite file. The default; needs no setup. */
        SQLITE,
        /** A MySQL server. */
        MYSQL,
        /** A MariaDB server (MySQL dialect, MariaDB driver when present). */
        MARIADB;

        /**
         * Returns the lowercase config spelling.
         *
         * @return for example {@code sqlite}
         */
        public @NotNull String configName() {
            return name().toLowerCase(Locale.ROOT);
        }

        /**
         * Returns whether this type talks to a remote server.
         *
         * @return {@code true} for MySQL and MariaDB
         */
        public boolean isRemote() {
            return this != SQLITE;
        }
    }

    /**
     * MySQL/MariaDB connection settings.
     *
     * @param host       server host name
     * @param port       server port
     * @param database   database (schema) name
     * @param username   user name
     * @param password   password, possibly empty
     * @param properties extra JDBC properties
     */
    public record MySql(@NotNull String host, int port, @NotNull String database, @NotNull String username,
                        @NotNull String password, @NotNull Map<String, String> properties) {

        /** Validates and copies the record components. */
        public MySql {
            Objects.requireNonNull(host, "host");
            Objects.requireNonNull(database, "database");
            Objects.requireNonNull(username, "username");
            Objects.requireNonNull(password, "password");
            properties = Map.copyOf(Objects.requireNonNull(properties, "properties"));
        }

        /** Hides the password so settings can be logged safely. */
        @Override
        public @NotNull String toString() {
            return "MySql[host=" + host + ", port=" + port + ", database=" + database + ", username=" + username
                    + ", password=" + (password.isEmpty() ? "<empty>" : "<hidden>") + ", properties=" + properties + "]";
        }
    }

    /**
     * HikariCP pool settings.
     *
     * @param maximumPoolSize   most open connections (remote databases only)
     * @param minimumIdle       idle connections kept open (remote databases only)
     * @param connectionTimeout how long to wait for a free connection
     * @param maxLifetime       how long a connection lives before it is replaced
     */
    public record Pool(int maximumPoolSize, int minimumIdle, @NotNull Duration connectionTimeout,
                       @NotNull Duration maxLifetime) {

        /** Validates the record components. */
        public Pool {
            Objects.requireNonNull(connectionTimeout, "connectionTimeout");
            Objects.requireNonNull(maxLifetime, "maxLifetime");
            if (maximumPoolSize < 1 || minimumIdle < 0 || minimumIdle > maximumPoolSize) {
                throw new IllegalArgumentException("Invalid pool sizes: max " + maximumPoolSize + ", idle " + minimumIdle);
            }
        }
    }

    static @NotNull StorageSettings read(@NotNull SettingsReader reader) {
        StorageType type = reader.enumValue("type", StorageType.SQLITE, StorageType::valueOf);

        String prefix = reader.string("table-prefix", DEFAULT_PREFIX).trim();
        if (!TABLE_PREFIX.matcher(prefix).matches()) {
            reader.warn("table-prefix", "'" + prefix + "' may only use letters, digits and _ (up to 32), using "
                    + DEFAULT_PREFIX);
            prefix = DEFAULT_PREFIX;
        }

        String file = reader.string("sqlite.file", DEFAULT_SQLITE_FILE).trim();
        if (!SQLITE_FILE.matcher(file).matches() || file.startsWith(".")) {
            reader.warn("sqlite.file", "'" + file + "' must be a plain file name, using " + DEFAULT_SQLITE_FILE);
            file = DEFAULT_SQLITE_FILE;
        }

        MySql mysql = new MySql(
                reader.string("mysql.host", "localhost").trim(),
                reader.intBetween("mysql.port", 3306, 1, 65_535),
                reader.string("mysql.database", "claimmarket").trim(),
                reader.string("mysql.username", "root"),
                reader.string("mysql.password", ""),
                reader.stringMap("mysql.properties"));

        int maxPool = reader.intBetween("pool.maximum-pool-size", 8, 1, 64);
        int minIdle = reader.intBetween("pool.minimum-idle", 2, 0, maxPool);
        Pool pool = new Pool(maxPool, minIdle,
                reader.duration("pool.connection-timeout", Duration.ofSeconds(10), Duration.ofMillis(250)),
                reader.duration("pool.max-lifetime", Duration.ofMinutes(30), Duration.ofSeconds(30)));

        return new StorageSettings(type, prefix, file, mysql, pool);
    }
}
