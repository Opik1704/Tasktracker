package com.site.webapp.config;

import org.springframework.boot.tomcat.TomcatConnectorCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class TomcatConfig {

    @Bean
    public TomcatConnectorCustomizer uploadContinueTiming() {
        // Позволяем отклонить слишком большой Content-Length до отправки 100 Continue.
        return connector -> connector.setProperty("continueResponseTiming", "onRead");
    }
}
