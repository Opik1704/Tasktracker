package com.site.webapp.config;

import com.site.webapp.service.FileStorageService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockMultipartFile;

import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3ConfigTest {

    @Test
    void configuredClientCanWriteReadAndDeleteFromPrivateEndpoint() throws Exception {
        AtomicReference<byte[]> stored = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/test-bucket/", exchange -> {
            try (exchange) {
                String authorization = exchange.getRequestHeaders().getFirst("Authorization");
                if (authorization == null || !authorization.contains("Credential=local-test-access/")) {
                    exchange.sendResponseHeaders(403, -1);
                    return;
                }
                switch (exchange.getRequestMethod()) {
                    case "PUT" -> {
                        stored.set(exchange.getRequestBody().readAllBytes());
                        exchange.sendResponseHeaders(200, -1);
                    }
                    case "GET" -> {
                        byte[] bytes = stored.get();
                        exchange.sendResponseHeaders(200, bytes.length);
                        exchange.getResponseBody().write(bytes);
                    }
                    case "DELETE" -> {
                        stored.set(null);
                        exchange.sendResponseHeaders(204, -1);
                    }
                    default -> exchange.sendResponseHeaders(405, -1);
                }
            }
        });
        server.start();
        try {
            byte[] contents = {8, 24, 32};
            new ApplicationContextRunner().withUserConfiguration(S3Config.class)
                    .withBean(FileStorageService.class)
                    .withPropertyValues("aws.s3.endpoint=http://127.0.0.1:" + server.getAddress().getPort(),
                            "aws.s3.region=us-east-1", "aws.s3.bucket-name=test-bucket",
                            "aws.s3.access-key=local-test-access", "aws.s3.secret-key=local-test-secret")
                    .run(context -> {
                        FileStorageService storage = context.getBean(FileStorageService.class);
                        String key = storage.uploadFile(new MockMultipartFile("files", "test.txt",
                                "text/plain", contents), "attachments", "txt");
                        assertTrue(key.endsWith(".txt"));
                        assertFalse(key.endsWith("..txt"));
                        try (var stream = storage.downloadFile(key)) {
                            assertArrayEquals(contents, stream.readAllBytes());
                        }
                        storage.deleteFile(key);
                        assertNull(stored.get());
                    });
        } finally {
            server.stop(0);
        }
    }

    @Test
    void blankAccessKeyPreventsClientStartup() {
        new ApplicationContextRunner().withUserConfiguration(S3Config.class)
                .withPropertyValues("aws.s3.endpoint=http://127.0.0.1:1", "aws.s3.region=us-east-1",
                        "aws.s3.bucket-name=test-bucket", "aws.s3.access-key=", "aws.s3.secret-key=local-test-secret")
                .run(context -> assertTrue(context.getStartupFailure() != null
                        && context.getStartupFailure().getMessage().contains("aws.s3.access-key")));
    }
}
