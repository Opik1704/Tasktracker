package com.site.webapp.config;

import com.site.webapp.models.Task;
import org.h2.tools.RunScript;
import org.junit.jupiter.api.Test;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TaskStatusMigrationTest {

    @Test
    void migrationAcceptsAllTaskStatuses() throws Exception {
        try (var connection = DriverManager.getConnection("jdbc:h2:mem:task-status-migration;MODE=PostgreSQL");
             var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE tasks (status VARCHAR(255) NOT NULL CONSTRAINT tasks_status_check
                        CHECK (status IN ('NEW','IN_PROGRESS','TESTING','REVIEW','COMPLETED')))
                    """);
            try (var migration = new InputStreamReader(getClass().getResourceAsStream(
                    "/db/migration/V11__allow_all_task_statuses.sql"), StandardCharsets.UTF_8)) {
                RunScript.execute(connection, migration);
            }
            try (var insert = connection.prepareStatement("INSERT INTO tasks(status) VALUES (?)")) {
                for (Task.TaskStatus status : Task.TaskStatus.values()) {
                    insert.setString(1, status.name());
                    assertEquals(1, insert.executeUpdate());
                }
            }
        }
    }
}
