package com.apiprobe.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * One-time database setup that runs AFTER schema.sql has created the tables.
 *
 * Two SQLite pragmas are applied here:
 *   - journal_mode=WAL : Write-Ahead Logging lets readers work while a writer
 *     is busy. It is a persistent property of the database file, so running it
 *     once at startup is enough.
 *   - busy_timeout     : how long SQLite waits for a locked database before
 *     giving up with "database is locked". This setting applies to the startup
 *     connection; pooled connections rely on WAL and short writes instead.
 *
 * The default data/ directory is kept in the repository via data/.gitkeep, so
 * SQLite can create the database file on first run.
 */
@Configuration
public class DatabaseConfig {

    private static final Logger log = LoggerFactory.getLogger(DatabaseConfig.class);

    @Bean
    public ApplicationRunner databaseInitializer(JdbcTemplate jdbcTemplate, Environment environment) {
        return args -> {
            // spring.datasource.url looks like "jdbc:sqlite:./data/apiprobe.db".
            String jdbcUrl = environment.getProperty("spring.datasource.url", "jdbc:sqlite:./data/apiprobe.db");
            String dbPath = jdbcUrl.substring("jdbc:sqlite:".length());

            // WAL mode answers with the resulting mode; executing it is enough.
            jdbcTemplate.execute("PRAGMA journal_mode=WAL");
            jdbcTemplate.execute("PRAGMA busy_timeout=5000");

            // Foreign keys are enabled per connection by Hikari (connection-init-sql).
            // This count also proves that schema.sql created the tables.
            Integer collectionCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM collections", Integer.class);
            log.info("SQLite ready at {} (collections={}, journal_mode=WAL, busy_timeout=5000ms)",
                    dbPath, collectionCount);
        };
    }
}
