package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import io.kubernetes.client.openapi.apis.CustomObjectsApi;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class MysqlControllerServiceImplTest {

    @Test
    @DisplayName("Should record ADD metric and last event timestamp when status update is disabled")
    void shouldHandleAddEvent_andRecordMetrics() {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        properties.getController().setUpdateStatus(false);

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MysqlControllerServiceImpl service = new MysqlControllerServiceImpl(properties, meterRegistry);
        CustomObjectsApi api = mock(CustomObjectsApi.class);

        Map<String, Object> resource = Map.of(
                "metadata", Map.of("name", "mysql-cluster-a", "namespace", "default", "resourceVersion", "42"),
                "spec", Map.of(
                        "mysql-version", 8.0,
                        "mysql-db-encoding", "utf8",
                        "cluster-size", 5));

        service.handleEvent(api, "database.hinlam.io", "v1alpha1", "mysqls", "ADDED", resource);

        assertThat(service.getLastEventTimestamp()).isNotNull();
        assertThat(meterRegistry.get("mysql.crd.events.total").tag("type", "ADD").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Should record DELETE metric when MySQL resource is deleted")
    void shouldHandleDeleteEvent_andRecordMetrics() {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MysqlControllerServiceImpl service = new MysqlControllerServiceImpl(properties, meterRegistry);
        CustomObjectsApi api = mock(CustomObjectsApi.class);

        Map<String, Object> resource = Map.of(
                "metadata", Map.of("name", "mysql-cluster-a", "namespace", "default", "resourceVersion", "99"));

        service.handleEvent(api, "database.hinlam.io", "v1alpha1", "mysqls", "DELETED", resource);

        assertThat(meterRegistry.get("mysql.crd.events.total").tag("type", "DELETED").counter().count()).isEqualTo(1.0);
    }
}
