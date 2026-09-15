package net.lab1024.sa.base.config;

import com.alibaba.druid.pool.DruidDataSource;
import com.alibaba.druid.pool.vendor.MySqlExceptionSorter;
import com.alibaba.druid.pool.vendor.MySqlValidConnectionChecker;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DataSourceConfigTest {

    @Test
    void mysqlConnectionValidationMustRemainEnabledWhenP6SpyWrapsDriver() {
        DataSourceConfig config = new DataSourceConfig();
        config.driver = "com.p6spy.engine.spy.P6SpyDriver";
        config.url = "jdbc:p6spy:mysql://127.0.0.1:3306/test";
        config.username = "test";
        config.password = "test";
        config.initialSize = 0;
        config.minIdle = 0;
        config.maxActive = 1;
        config.maxWait = 1000L;
        config.timeBetweenEvictionRunsMillis = 60000L;
        config.minEvictableIdleTimeMillis = 300000L;
        config.filters = "stat";

        DruidDataSource dataSource = (DruidDataSource) config.druidDataSource();
        try {
            assertTrue(dataSource.isTestOnBorrow());
            assertInstanceOf(MySqlValidConnectionChecker.class, dataSource.getValidConnectionChecker());
            assertInstanceOf(MySqlExceptionSorter.class, dataSource.getExceptionSorter());
        } finally {
            dataSource.close();
        }
    }
}
