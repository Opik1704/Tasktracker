package com.site.webapp.controllers;

import com.site.webapp.models.User;
import com.site.webapp.repo.UserRepository;
import com.site.webapp.service.FileStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import static java.net.http.HttpRequest.BodyPublishers.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "server.address=127.0.0.1")
class MultipartLimitsTest {

    private static final int MIB = 1024 * 1024;

    @LocalServerPort private int port;
    @Autowired private UserRepository users;
    @Autowired private PasswordEncoder passwordEncoder;
    @MockitoBean private FileStorageService storage;

    @Test
    void realHttpUploadHonorsFileAndRequestLimits() throws Exception {
        String email = UUID.randomUUID() + "@example.test";
        String password = "test-password";
        users.saveAndFlush(new User("Task", "Owner", email, passwordEncoder.encode(password), null, null));
        when(storage.uploadFile(any(), eq("task-attachments"), eq("pdf")))
                .thenAnswer(call -> "test/" + UUID.randomUUID());

        try (HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager())
                .proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(5)).build()) {
            String loginToken = csrfToken(http, "/authorization");
            var login = http.send(request("/authorization").header("X-CSRF-TOKEN", loginToken)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(ofString("email=" + email + "&password=" + password)).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(302, login.statusCode());
            String csrf = csrfToken(http, "/all-tasks");

            assertEquals(302, upload(http, csrf, 15 * MIB));
            assertEquals(302, upload(http, csrf, 15 * MIB, 15 * MIB));
            assertEquals(413, upload(http, csrf, 15 * MIB + 1));
            assertEquals(413, upload(http, csrf, 11 * MIB, 11 * MIB, 11 * MIB));
        }
        verify(storage, times(3)).uploadFile(any(), eq("task-attachments"), eq("pdf"));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(30));
    }

    private String csrfToken(HttpClient http, String path) throws Exception {
        var response = http.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        var matcher = Pattern.compile("name=\"_csrf\" value=\"([^\"]+)\"").matcher(response.body());
        assertTrue(matcher.find());
        return matcher.group(1);
    }

    private int upload(HttpClient http, String csrf, int... sizes) throws Exception {
        String boundary = "test-upload-boundary";
        String start = "--" + boundary + "\r\nContent-Disposition: form-data; name=";
        List<HttpRequest.BodyPublisher> parts = new ArrayList<>();
        parts.add(ofString(start + "\"title\"\r\n\r\nHTTP upload\r\n"));
        parts.add(ofString(start + "\"priority\"\r\n\r\nHIGH\r\n"));
        for (int index = 0; index < sizes.length; index++) {
            parts.add(ofString(start + "\"files\"; filename=\"file" + index
                    + ".pdf\"\r\nContent-Type: application/pdf\r\n\r\n%PDF-1.4\n"));
            parts.add(ofByteArray(new byte[sizes[index] - 9]));
            parts.add(ofString("\r\n"));
        }
        parts.add(ofString("--" + boundary + "--\r\n"));
        return http.send(request("/all-tasks").expectContinue(true).header("X-CSRF-TOKEN", csrf)
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(concat(parts.toArray(HttpRequest.BodyPublisher[]::new))).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
