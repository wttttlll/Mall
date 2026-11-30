package com.mallagent.bootstrap.migration;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.output.MigrateResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 独立 Flyway 迁移入口，供 Kubernetes Job 使用。
 *
 * <p>不启动 Spring 上下文，不加载 Web/Security/Redis/RabbitMQ，只依赖 MySQL。
 * 通过 Spring Boot 可执行 JAR 的 PropertiesLauncher 启动：</p>
 *
 * <pre>
 * java -Dloader.main=com.mallagent.bootstrap.migration.FlywayMigrationApplication \
 *   -cp /app/app.jar org.springframework.boot.loader.launch.PropertiesLauncher
 * </pre>
 */
public final class FlywayMigrationApplication {

    private static final Logger log = LoggerFactory.getLogger(FlywayMigrationApplication.class);

    private FlywayMigrationApplication() {
    }

    public static void main(String[] args) {
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(jdbcUrl(), requireEnv("MYSQL_USER"), requireEnv("MYSQL_PASSWORD"))
                    .locations("classpath:db/migration")
                    .load();
            MigrateResult result = flyway.migrate();
            MigrationInfo current = flyway.info().current();
            log.info("Flyway migration completed: executed={}, currentVersion={}",
                    result.migrationsExecuted,
                    current == null ? "none" : current.getVersion());
            System.exit(0);
        } catch (Exception ex) {
            log.error("Flyway migration failed", ex);
            System.exit(1);
        }
    }

    private static String jdbcUrl() {
        return "jdbc:mysql://" + requireEnv("MYSQL_HOST") + ":" + requireEnv("MYSQL_PORT")
                + "/" + requireEnv("MYSQL_DATABASE")
                + "?useUnicode=true&characterEncoding=UTF-8&useSSL=false"
                + "&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai";
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Missing required environment variable: " + name);
        }
        return value;
    }
}
