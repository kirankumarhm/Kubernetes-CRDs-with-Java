package com.example.mysqlcrd.service;

import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;

import java.nio.file.Path;
import java.util.List;

/**
 * Serializes a {@link V1CustomResourceDefinition} to JSON and YAML manifest files.
 */
public interface MysqlCrdExportService {

    /**
     * Exports the given CRD to JSON and YAML files inside the configured output directory.
     *
     * @param crd CRD definition to serialize
     * @return paths of the generated manifest files
     */
    List<Path> export(V1CustomResourceDefinition crd);
}
