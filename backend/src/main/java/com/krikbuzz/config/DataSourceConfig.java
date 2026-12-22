package com.krikbuzz.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Builds the DataSource from DATABASE_URL (bound to app.db.url).
 *
 * <p>Accepts "postgres://" / "postgresql://" URLs (Neon style, with or without
 * credentials and query parameters) and already-formed "jdbc:postgresql://" URLs.
 * When the value is empty, uses in-memory H2 in PostgreSQL mode for local dev.
 * When PORT is set (a hosting platform such as Render) and DATABASE_URL is empty,
 * startup fails instead of silently using an in-memory database.</p>
 */
@Configuration
public class DataSourceConfig {

    public static final String H2_URL =
            "jdbc:h2:mem:krikbuzz;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";

    @Bean
    public DataSource dataSource(
            @Value("${app.db.url:}") String rawUrl,
            @Value("${PORT:}") String port) {
        HikariConfig config = new HikariConfig();
        config.setPoolName("krikbuzz-pool");
        config.setMaximumPoolSize(5);

        if (rawUrl == null || rawUrl.isBlank()) {
            if (port != null && !port.isBlank()) {
                throw new IllegalStateException(
                        "PORT is set but DATABASE_URL is empty. Refusing to start with "
                                + "in-memory H2 in production. Set DATABASE_URL to the Postgres URL.");
            }
            config.setDriverClassName("org.h2.Driver");
            config.setJdbcUrl(H2_URL);
            config.setUsername("sa");
            config.setPassword("");
            return new HikariDataSource(config);
        }

        String url = rawUrl.trim();
        if (url.startsWith("jdbc:h2:")) {
            config.setDriverClassName("org.h2.Driver");
            config.setJdbcUrl(url);
            config.setUsername("sa");
            config.setPassword("");
        } else if (url.startsWith("jdbc:postgresql:")) {
            config.setDriverClassName("org.postgresql.Driver");
            config.setJdbcUrl(url);
        } else if (url.startsWith("postgres://") || url.startsWith("postgresql://")) {
            URI uri = URI.create(url);
            if (uri.getHost() == null || uri.getRawPath() == null || uri.getRawPath().length() <= 1) {
                throw new IllegalStateException("DATABASE_URL is not a valid Postgres URL");
            }
            StringBuilder jdbc = new StringBuilder("jdbc:postgresql://").append(uri.getHost());
            if (uri.getPort() != -1) {
                jdbc.append(':').append(uri.getPort());
            }
            jdbc.append(uri.getRawPath());
            if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
                jdbc.append('?').append(uri.getRawQuery());
            }
            config.setDriverClassName("org.postgresql.Driver");
            config.setJdbcUrl(jdbc.toString());

            String userInfo = uri.getRawUserInfo();
            if (userInfo != null && !userInfo.isBlank()) {
                int colon = userInfo.indexOf(':');
                String user = colon >= 0 ? userInfo.substring(0, colon) : userInfo;
                String pass = colon >= 0 ? userInfo.substring(colon + 1) : "";
                config.setUsername(URLDecoder.decode(user, StandardCharsets.UTF_8));
                config.setPassword(URLDecoder.decode(pass, StandardCharsets.UTF_8));
            }
        } else {
            throw new IllegalStateException(
                    "DATABASE_URL must start with postgres://, postgresql:// or jdbc:postgresql://");
        }

        return new HikariDataSource(config);
    }
}
