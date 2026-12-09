package com.rss;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.support.SpringBootServletInitializer;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.boot.builder.SpringApplicationBuilder;

@SpringBootApplication
@EnableScheduling
public class RssApplication extends SpringBootServletInitializer {

    @Override
    protected SpringApplicationBuilder configure(SpringApplicationBuilder builder) {
        return builder.sources(RssApplication.class);
    }

    public static void main(String[] args) {
        // Make the JVM DNS cache explicit: UrlGuard resolves a host to check it, then the HTTP client
        // resolves it again. With the same positive cache TTL both see the same answer for 60 s,
        // which narrows the DNS rebinding window. (UrlGuard sets the same values for WAR deployments.)
        java.security.Security.setProperty("networkaddress.cache.ttl", "60");
        java.security.Security.setProperty("networkaddress.cache.negative.ttl", "10");
        SpringApplication.run(RssApplication.class, args);
    }
}
