package com.apiprobe;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Entry point of the API Probe application.
 *
 * @SpringBootApplication is a combination of three annotations:
 *   - @Configuration      -> this class can define beans
 *   - @EnableAutoConfiguration -> Spring Boot configures beans for us
 *     (Tomcat, JdbcTemplate, Jackson, the SQLite connection pool, ...)
 *   - @ComponentScan      -> every class under com.apiprobe annotated with
 *     @Component / @Service / @Controller / @RestController is discovered
 *     automatically.
 */
@SpringBootApplication
public class ApiProbeApplication {

    public static void main(String[] args) {
        // Must happen BEFORE the Spring context starts: Hikari opens the SQLite
        // file (and schema.sql runs) while the context is being built.
        createDatabaseDirectory();
        SpringApplication.run(ApiProbeApplication.class, args);
    }

    /**
     * SQLite creates the database file itself, but it will NOT create the
     * parent directory. We resolve ${DB_PATH:./data/apiprobe.db} the same way
     * Spring does: a JVM system property (-DDB_PATH=...) wins over an OS
     * environment variable (DB_PATH=...), and both fall back to the default.
     */
    private static void createDatabaseDirectory() {
        String dbPath = System.getProperty("DB_PATH");
        if (dbPath == null || dbPath.isBlank()) {
            dbPath = System.getenv("DB_PATH");
        }
        if (dbPath == null || dbPath.isBlank()) {
            dbPath = "./data/apiprobe.db";
        }
        Path parentDirectory = Path.of(dbPath).toAbsolutePath().getParent();
        try {
            if (parentDirectory != null) {
                Files.createDirectories(parentDirectory);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not create database directory: " + parentDirectory, e);
        }
    }
}
