package com.alphaxine.alphavyne.platform.common.http;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The one outbound HTTP client used by the storage and secret adapters (timeout configurable, no redirects followed). */
@Configuration
public class HttpPortConfig {
    @Bean
    public HttpPort httpPort(@Value("${alphavyne.http.timeout-seconds:15}") int timeoutSeconds) {
        return HttpPort.jdk(Duration.ofSeconds(Math.max(1, timeoutSeconds)));
    }
}
