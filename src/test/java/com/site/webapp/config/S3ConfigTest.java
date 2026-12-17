package com.site.webapp.config;

import com.site.webapp.service.FileStorageService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockMultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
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
                        stored.set(readObject(exchange));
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

    private static byte[] readObject(HttpExchange exchange) throws IOException {
        InputStream body = exchange.getRequestBody();
        String encoding = exchange.getRequestHeaders().getFirst("Content-Encoding");
        String payloadHash = exchange.getRequestHeaders().getFirst("x-amz-content-sha256");
        boolean chunkedEncoding = encoding != null && Arrays.stream(encoding.split(","))
                .anyMatch(value -> "aws-chunked".equalsIgnoreCase(value.trim()));
        boolean signedStream = payloadHash != null && payloadHash.startsWith("STREAMING-");
        if (!chunkedEncoding && !signedStream) {
            return body.readAllBytes();
        }

        ByteArrayOutputStream decoded = new ByteArrayOutputStream();
        int chunkSize;
        while ((chunkSize = Integer.parseInt(readLine(body).split(";", 2)[0], 16)) != 0) {
            byte[] chunk = body.readNBytes(chunkSize);
            if (chunk.length != chunkSize || !readLine(body).isEmpty()) {
                throw new IOException("Invalid S3 chunk body");
            }
            decoded.write(chunk);
        }
        while (!readLine(body).isEmpty()) {
            // Optional checksum trailers follow the last chunk.
        }
        String length = exchange.getRequestHeaders().getFirst("x-amz-decoded-content-length");
        if (length == null || decoded.size() != Long.parseLong(length) || body.read() != -1) {
            throw new IOException("Invalid S3 decoded content length");
        }
        return decoded.toByteArray();
    }

    private static String readLine(InputStream body) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int next;
        while ((next = body.read()) != -1 && next != '\r') {
            line.write(next);
        }
        if (next != '\r' || body.read() != '\n') {
            throw new IOException("Missing S3 chunk line ending");
        }
        return line.toString(StandardCharsets.US_ASCII);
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
