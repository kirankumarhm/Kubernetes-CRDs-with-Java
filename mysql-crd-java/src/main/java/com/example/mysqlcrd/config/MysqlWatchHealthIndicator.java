package com.example.mysqlcrd.config;

import com.example.mysqlcrd.service.MysqlControllerService;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Instant;

/**
 * Spring Boot Actuator {@link HealthIndicator} reporting the live status of the
 * MySQL Kubernetes watch controller.
 */
@Component("mysqlWatcher")
public class MysqlWatchHealthIndicator implements HealthIndicator {

    private final MysqlCrdProperties properties;
    private final MysqlControllerService controllerService;

    public MysqlWatchHealthIndicator(
            MysqlCrdProperties properties,
            MysqlControllerService controllerService) {
        this.properties = properties;
        this.controllerService = controllerService;
    }

    @Override
    public Health health() {
        if (!properties.getController().isEnabled()) {
            return Health.up()
                    .withDetail("mode", "crd-generator-only")
                    .withDetail("watching", false)
                    .build();
        }

        boolean watching = controllerService.isWatching();
        Instant lastEvent = controllerService.getLastEventTimestamp();
        String lastError = controllerService.getLastError();

        Health.Builder builder = watching ? Health.up() : Health.down();
        builder.withDetail("mode", "controller")
                .withDetail("namespace", properties.getController().getNamespace())
                .withDetail("watching", watching);

        if (lastEvent != null) {
            builder.withDetail("lastEventAt", lastEvent.toString());
        }
        if (lastError != null) {
            builder.withDetail("lastError", lastError);
        }
        return builder.build();
    }
}
