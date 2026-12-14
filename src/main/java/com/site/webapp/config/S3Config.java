package com.site.webapp.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
/**
 * Конфигурация клиента S3 (MinIO/AWS).
 * Создает бин S3Client с настройками из application.properties:
 * - endpoint URL
 * - access key / secret key
 * - region
 * - path style access для MinIO
 */
@Configuration
public class S3Config {
    @Value("${aws.s3.endpoint}")
    private String endpoint;

    @Value("${aws.s3.access-key}")
    private String accessKey;

    @Value("${aws.s3.secret-key}")
    private String secretKey;

    @Value("${aws.s3.region}")
    private String region;

    @Value("${aws.s3.bucket-name}")
    private String bucket;

    @Bean
    public S3Client s3Client(){
        requireValue("aws.s3.access-key", accessKey);
        requireValue("aws.s3.secret-key", secretKey);
        requireValue("aws.s3.region", region);
        requireValue("aws.s3.bucket-name", bucket);
        AwsBasicCredentials credentials = AwsBasicCredentials.create(accessKey, secretKey);
        return S3Client.builder()
                .endpointOverride(storageEndpoint())
                .credentialsProvider(StaticCredentialsProvider.create(credentials))
                .region(Region.of(region))
                .forcePathStyle(true)
                .build();
    }

    private URI storageEndpoint() {
        requireValue("aws.s3.endpoint", endpoint);
        URI uri;
        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("Некорректный адрес aws.s3.endpoint");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))) {
            throw new IllegalStateException("Для aws.s3.endpoint нужен HTTP(S)-адрес без учётных данных");
        }
        return uri;
    }

    private void requireValue(String property, String value) {
        if (!StringUtils.hasText(value)) {
            throw new IllegalStateException("Не задан " + property);
        }
    }
}
