package com.novis.common.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.flyway.FlywayConfigurationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;

/**
 * Chooses the migration scripts for the database in use.
 *
 * <ul>
 *   <li>H2 (dev) and MySQL (docker-compose): {@code classpath:db/migration}</li>
 *   <li>PostgreSQL (hosted production, e.g. Neon): {@code classpath:db/migration-postgresql}</li>
 * </ul>
 *
 * Both sets create the same tables and columns; only the identity/number syntax differs.
 */
@Configuration
public class FlywayVendorConfig {
    private static final Logger log = LoggerFactory.getLogger(FlywayVendorConfig.class);

    static final String POSTGRES_LOCATION = "classpath:db/migration-postgresql";

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE) // run after Spring Boot applies spring.flyway.* properties
    public FlywayConfigurationCustomizer vendorSpecificMigrations(
            @Value("${spring.datasource.url:}") String datasourceUrl) {
        return configuration -> {
            if (isPostgres(datasourceUrl)) {
                log.info("PostgreSQL detected, using migrations from {}", POSTGRES_LOCATION);
                configuration.locations(POSTGRES_LOCATION);
            }
        };
    }

    static boolean isPostgres(String url) {
        return url != null && url.trim().toLowerCase().startsWith("jdbc:postgresql:");
    }
}
