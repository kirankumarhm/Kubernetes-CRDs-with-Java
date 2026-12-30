package com.example.mysqlcrd.service;

import io.kubernetes.client.openapi.ApiClient;

import java.util.Map;

/**
 * Reconciles the real Kubernetes workload resources backing a {@code MySQL} custom resource:
 * an auth {@code Secret}, headless {@code Service}, client {@code Service}, and {@code StatefulSet}.
 */
public interface MysqlWorkloadReconcilerService {

    /**
     * Ensures the backing Secret, Services, and StatefulSet exist and match the desired
     * {@code MySQL} custom resource spec.
     *
     * @param client   initialized Kubernetes API client
     * @param resource raw {@code MySQL} custom resource map from the watch stream
     * @return summary of reconciled workload resources (e.g. replicas and image used)
     */
    String reconcile(ApiClient client, Map<String, Object> resource);
}
