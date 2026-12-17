package com.site.webapp;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import java.util.Map;
import java.util.UUID;

import static java.util.Map.entry;

public class IsolatedTestContext implements ApplicationContextInitializer<ConfigurableApplicationContext> {

    @Override
    public void initialize(ConfigurableApplicationContext context) {
        String databaseUrl = "jdbc:h2:mem:webapp-test-" + UUID.randomUUID() + ";MODE=PostgreSQL;NON_KEYWORDS=DAY";
        GenericApplicationContext applicationContext = (GenericApplicationContext) context;
        applicationContext.registerBean("dataSource", HikariDataSource.class, () -> {
            HikariDataSource dataSource = new HikariDataSource();
            dataSource.setDriverClassName("org.h2.Driver");
            dataSource.setJdbcUrl(databaseUrl);
            dataSource.setUsername("sa");
            dataSource.setPassword("");
            dataSource.setMaximumPoolSize(4);
            new ResourceDatabasePopulator(new ClassPathResource(
                    "org/springframework/session/jdbc/schema-h2.sql")).execute(dataSource);
            return dataSource;
        });

        context.getEnvironment().setActiveProfiles("dev", "test");
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("isolatedTests", Map.ofEntries(
                entry("spring.datasource.url", databaseUrl),
                entry("spring.flyway.enabled", "false"),
                entry("spring.jpa.hibernate.ddl-auto", "create-drop"),
                entry("spring.jpa.properties.hibernate.hbm2ddl.import_files", "fixtures/test-roles.sql"),
                entry("spring.jpa.show-sql", "false"),
                entry("spring.session.jdbc.initialize-schema", "always"),
                entry("aws.s3.endpoint", "http://127.0.0.1:1"),
                entry("aws.s3.region", "us-east-1"),
                entry("aws.s3.bucket-name", "test-bucket"),
                entry("aws.s3.access-key", "test-storage-access"),
                entry("aws.s3.secret-key", "test-storage-secret"),
                entry("spring.security.oauth2.client.registration.google.client-id", "test-client"),
                entry("spring.security.oauth2.client.registration.google.client-secret", "test-client-secret"),
                entry("app.upload.dir", "target/test-uploads"),
                entry("app.scheduling.cron.weekly-plan", "-"),
                entry("app.scheduling.cron.daily-plan", "-"),
                entry("app.scheduling.cron.urgent-reminders", "-"),
                entry("app.scheduling.cron.cleanup-notifications", "-"),
                entry("app.scheduling.cron.cleanup-invites", "-")
        )));
    }
}
