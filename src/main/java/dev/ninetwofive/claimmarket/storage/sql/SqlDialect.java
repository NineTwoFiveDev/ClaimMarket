package dev.ninetwofive.claimmarket.storage.sql;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.jetbrains.annotations.NotNull;

/**
 * The SQL differences between SQLite and MySQL/MariaDB that ClaimMarket relies on. Everything else is portable.
 */
public enum SqlDialect {

    /** SQLite 3.24 or newer. */
    SQLITE {
        @Override
        public @NotNull String uuidType() {
            return "TEXT";
        }

        @Override
        public @NotNull String textType(int maxLength) {
            return "TEXT";
        }

        @Override
        public @NotNull String tableOptions() {
            return "";
        }

        @Override
        public @NotNull String blobType() {
            return "BLOB";
        }

        @Override
        public @NotNull String forUpdate() {
            // SQLite locks the whole database for a write transaction, and ClaimMarket uses one connection.
            return "";
        }

        @Override
        public boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name, int timeoutSeconds) {
            // A SQLite file is only ever used by one server, and the pool has a single connection.
            return true;
        }

        @Override
        public void releaseMigrationLock(@NotNull Connection connection, @NotNull String name) {
            // Nothing to release; see acquireMigrationLock.
        }
    },

    /** MySQL 8 or MariaDB 10.5 or newer. */
    MYSQL {
        @Override
        public @NotNull String uuidType() {
            return "CHAR(36)";
        }

        @Override
        public @NotNull String textType(int maxLength) {
            return "VARCHAR(" + maxLength + ")";
        }

        @Override
        public @NotNull String tableOptions() {
            return " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci";
        }

        @Override
        public @NotNull String blobType() {
            // Up to 16 MB; a shulker box full of written books can pass BLOB's 64 KB.
            return "MEDIUMBLOB";
        }

        @Override
        public @NotNull String forUpdate() {
            return " FOR UPDATE";
        }

        @Override
        public boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name, int timeoutSeconds)
                throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement("SELECT GET_LOCK(?, ?)")) {
                statement.setString(1, name);
                statement.setInt(2, timeoutSeconds);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() && result.getInt(1) == 1;
                }
            }
        }

        @Override
        public void releaseMigrationLock(@NotNull Connection connection, @NotNull String name) throws SQLException {
            try (PreparedStatement statement = connection.prepareStatement("SELECT RELEASE_LOCK(?)")) {
                statement.setString(1, name);
                statement.executeQuery().close();
            }
        }
    };

    /**
     * Returns the column type used to store a UUID as text.
     *
     * @return the SQL type
     */
    public abstract @NotNull String uuidType();

    /**
     * Returns a bounded text column type.
     *
     * @param maxLength the maximum length in characters
     * @return the SQL type
     */
    public abstract @NotNull String textType(int maxLength);

    /**
     * Returns the suffix appended to {@code CREATE TABLE} statements.
     *
     * @return the table options, possibly empty
     */
    public abstract @NotNull String tableOptions();

    /**
     * Returns the column type for serialised items.
     *
     * @return the SQL type
     */
    public abstract @NotNull String blobType();

    /**
     * Returns the suffix that locks the rows a {@code SELECT} reads until the transaction ends, so a
     * read-check-write sequence cannot interleave with another server's.
     *
     * @return the suffix, possibly empty
     */
    public abstract @NotNull String forUpdate();

    /**
     * Takes a database-wide lock so two servers sharing a database do not migrate it at the same time.
     *
     * @param connection     the connection that will run the migration
     * @param name           the lock name
     * @param timeoutSeconds how long to wait
     * @return {@code true} if the lock was obtained
     * @throws SQLException if the database rejects the call
     */
    public abstract boolean acquireMigrationLock(@NotNull Connection connection, @NotNull String name,
                                                 int timeoutSeconds) throws SQLException;

    /**
     * Releases the lock taken by {@link #acquireMigrationLock}.
     *
     * @param connection the same connection
     * @param name       the lock name
     * @throws SQLException if the database rejects the call
     */
    public abstract void releaseMigrationLock(@NotNull Connection connection, @NotNull String name)
            throws SQLException;

}
