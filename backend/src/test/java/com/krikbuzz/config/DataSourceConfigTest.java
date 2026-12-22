package com.krikbuzz.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

class DataSourceConfigTest {

    private final DataSourceConfig config = new DataSourceConfig();

    @Test
    void failsWhenPortIsSetButDatabaseUrlIsEmpty() {
        assertThatThrownBy(() -> config.dataSource("", "10000"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DATABASE_URL");
        assertThatThrownBy(() -> config.dataSource("   ", "8080"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void usesInMemoryH2LocallyWhenPortIsNotSet() {
        DataSource dataSource = config.dataSource("", "");
        try {
            assertThat(dataSource).isInstanceOf(HikariDataSource.class);
            HikariDataSource hikari = (HikariDataSource) dataSource;
            assertThat(hikari.getJdbcUrl()).isEqualTo(DataSourceConfig.H2_URL);
        } finally {
            ((HikariDataSource) dataSource).close();
        }
    }
}
