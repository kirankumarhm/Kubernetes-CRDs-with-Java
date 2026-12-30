package com.example.mysqlcrd.service;

import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;

/**
 * Builds the Kubernetes {@link V1CustomResourceDefinition} model programmatically
 * using the official Kubernetes Java Client builders.
 */
public interface MysqlCrdBuilderService {

    /**
     * Constructs the complete {@code apiextensions.k8s.io/v1} CRD definition
     * for the configured MySQL custom resource.
     *
     * @return populated {@link V1CustomResourceDefinition}
     */
    V1CustomResourceDefinition buildCrd();
}
