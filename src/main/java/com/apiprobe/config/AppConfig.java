package com.apiprobe.config;

import java.net.http.HttpClient;
import java.time.Duration;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Java-side configuration classes.
 *
 * @Configuration tells Spring: "this class contains @Bean methods".
 * Spring calls those methods once and stores the result in its IoC container;
 * other classes then receive the object through constructor injection.
 */
@Configuration
@EnableConfigurationProperties(RequestLimits.class)
public class AppConfig {

    /**
     * One shared HttpClient for the whole application.
     *
     * Why reuse a single instance?
     *   - HttpClient keeps a connection pool and selector threads underneath.
     *     Creating one per execution would leak threads and connections.
     *
     * Configuration choices:
     *   - connectTimeout: how long we wait to open the TCP connection.
     *   - followRedirects(NEVER): the user must see the real 3xx response
     *     instead of API Probe silently following it.
     *   - The SSL trust store stays at its default, so HTTPS certificate
     *     verification remains enabled.
     */
    @Bean
    public HttpClient httpClient() {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }
}
