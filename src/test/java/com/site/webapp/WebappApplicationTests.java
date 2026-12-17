package com.site.webapp;

import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
class WebappApplicationTests {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Environment environment;

    @Test
    void integrationContextUsesDisposableDatabaseAndNoScheduledJobs() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertTrue(connection.getMetaData().getURL().startsWith("jdbc:h2:mem:webapp-test-"));
        }
        assertEquals("false", environment.getProperty("spring.flyway.enabled"));
        assertEquals("-", environment.getProperty("app.scheduling.cron.urgent-reminders"));
    }
}
