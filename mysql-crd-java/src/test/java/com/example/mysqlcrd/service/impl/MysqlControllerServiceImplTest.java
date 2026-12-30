package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.service.MysqlWorkloadReconcilerService;
import io.kubernetes.client.openapi.apis.CustomObjectsApi;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MysqlControllerServiceImplTest {

    @Test
    @DisplayName("Should reconcile workload, record ADD metric, and update last event timestamp")
    void shouldHandleAddEvent_andReconcileWorkload() {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        properties.getController().setUpdateStatus(false);

        MysqlWorkloadReconcilerService reconciler = mock(MysqlWorkloadReconcilerService.class);
        when(reconciler.reconcile(any(), any())).thenReturn("StatefulSet=mysql-cluster-a (replicas=2)");

        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MysqlControllerServiceImpl service = new MysqlControllerServiceImpl(properties, reconciler, meterRegistry);
        CustomObjectsApi api = mock(CustomObjectsApi.class);

        Map<String, Object> resource = Map.of(
                "metadata", Map.of("name", "mysql-cluster-a", "namespace", "default", "resourceVersion", "42"),
                "spec", Map.of(
                        "mysql-version", 8.0,
                        "mysql-db-encoding", "utf8",
                        "cluster-size", 2));

        service.handleEvent(api, "database.hinlam.io", "v1alpha1", "mysqls", "ADDED", resource);

        verify(reconciler).reconcile(any(), eq(resource));
        assertThat(service.getLastEventTimestamp()).isNotNull();
        assertThat(meterRegistry.get("mysql.crd.events.total").tag("type", "ADD").counter().count()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("Should record DELETE metric without reconciling workload")
    void shouldHandleDeleteEvent_withoutReconciling() {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        MysqlWorkloadReconcilerService reconciler = mock(MysqlWorkloadReconcilerService.class);
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        MysqlControllerServiceImpl service = new MysqlControllerServiceImpl(properties, reconciler, meterRegistry);
        CustomObjectsApi api = mock(CustomObjectsApi.class);

        Map<String, Object> resource = Map.of(
                "metadata", Map.of("name", "mysql-cluster-a", "namespace", "default", "resourceVersion", "99"));

        service.handleEvent(api, "database.hinlam.io", "v1alpha1", "mysqls", "DELETED", resource);

        verify(reconciler, never()).reconcile(any(), any());
        assertThat(meterRegistry.get("mysql.crd.events.total").tag("type", "DELETED").counter().count()).isEqualTo(1.0);
    }
}
