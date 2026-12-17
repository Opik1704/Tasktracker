package com.site.webapp.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Конфигурация свойств вложений файлов.
 * Загружает настройки из application.properties с префиксом app.attachment:
 * - max-size: максимальный размер файла (по умолчанию 10MB)
 * - allowedTypes: разрешенные MIME-типы файлов
 * - forbiddenExtensions: запрещенные расширения файлов
 */

@Component
@ConfigurationProperties(prefix = "app.attachment")
public class AttachmentProperties {
    private long maxSizeBytes = 10485760;
    private Map<String, String> allowedTypes = new HashMap<>();
    private Set<String> forbiddenExtensions = new HashSet<>();

    public long getMaxSizeBytes() {
        return maxSizeBytes;
    }

    public void setMaxSizeBytes(long maxSizeBytes) {
        this.maxSizeBytes = maxSizeBytes;
    }

    public DataSize getMaxSize() {
        return DataSize.ofBytes(maxSizeBytes);
    }

    public void setMaxSize(DataSize maxSize) {
        this.maxSizeBytes = maxSize.toBytes();
    }

    public Map<String, String> getAllowedTypes() {
        return allowedTypes;
    }

    public void setAllowedTypes(Map<String, String> allowedTypes) {
        this.allowedTypes = allowedTypes;
    }

    public Set<String> getForbiddenExtensions() {
        return forbiddenExtensions;
    }

    public void setForbiddenExtensions(Set<String> forbiddenExtensions) {
        this.forbiddenExtensions = forbiddenExtensions;
    }
}
