package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.model.MysqlCrdConstants;
import com.example.mysqlcrd.service.MysqlCrdExportService;
import com.google.gson.Gson;
import io.kubernetes.client.openapi.JSON;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Exports a {@link V1CustomResourceDefinition} to pretty-printed JSON and YAML
 * using Gson + SnakeYAML (avoiding boolean serialization quirks in older YAML helpers).
 */
@Service
public class MysqlCrdExportServiceImpl implements MysqlCrdExportService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MysqlCrdExportServiceImpl.class);
    private static final Set<String> PRESERVED_EMPTY_KEYS = Set.of(MysqlCrdConstants.FIELD_STATUS);

    private final MysqlCrdProperties properties;
    private final Gson gson;
    private final Yaml yaml;

    /**
     * Creates the export service using the configured output directory.
     *
     * @param properties CRD configuration properties
     */
    public MysqlCrdExportServiceImpl(MysqlCrdProperties properties) {
        this.properties = properties;
        this.gson = JSON.getGson().newBuilder().setPrettyPrinting().create();

        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setPrettyFlow(true);
        this.yaml = new Yaml(options);
    }

    @Override
    public List<Path> export(V1CustomResourceDefinition crd) {
        Path baseDir = Path.of("").toAbsolutePath().normalize();
        Path outputDir = baseDir.resolve(properties.getOutputDir()).normalize();
        if (!outputDir.startsWith(baseDir)) {
            throw new IllegalArgumentException(
                    "Configured outputDir escapes workspace root: " + properties.getOutputDir());
        }

        try {
            Files.createDirectories(outputDir);
            String json = gson.toJson(crd);
            Object cleaned = cleanForKubernetes(gson.fromJson(json, Object.class));
            String cleanJson = gson.toJson(cleaned);
            String yamlContent = yaml.dump(cleaned);

            Path jsonFile = outputDir.resolve(MysqlCrdConstants.CRD_JSON_FILE);
            Path yamlFile = outputDir.resolve(MysqlCrdConstants.CRD_YAML_FILE);

            Files.writeString(jsonFile, cleanJson, StandardCharsets.UTF_8);
            Files.writeString(yamlFile, yamlContent, StandardCharsets.UTF_8);

            LOGGER.info("Exported CRD YAML -> {}", yamlFile);
            LOGGER.info("Exported CRD JSON -> {}", jsonFile);
            return List.of(yamlFile, jsonFile);
        } catch (IOException ex) {
            throw new UncheckedIOException("Failed to export CRD manifests", ex);
        }
    }

    /**
     * Removes empty builder-initialized collections (while preserving empty
     * {@code subresources.status: {}}) and normalizes integral doubles such as
     * {@code 3.0} back to {@code 3} so Kubernetes schema validation accepts them.
     */
    @SuppressWarnings("unchecked")
    private Object cleanForKubernetes(Object node) {
        if (node instanceof Map<?, ?> rawMap) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object cleanedValue = cleanForKubernetes(entry.getValue());
                boolean isEmptyMap = cleanedValue instanceof Map<?, ?> m && m.isEmpty();
                boolean isEmptyList = cleanedValue instanceof List<?> l && l.isEmpty();
                if (cleanedValue == null) {
                    continue;
                }
                if (isEmptyList) {
                    continue;
                }
                if (isEmptyMap && !PRESERVED_EMPTY_KEYS.contains(key)) {
                    continue;
                }
                result.put(key, cleanedValue);
            }
            return result;
        }
        if (node instanceof List<?> rawList) {
            return rawList.stream()
                    .map(this::cleanForKubernetes)
                    .toList();
        }
        if (node instanceof Double d && d % 1 == 0 && d >= Integer.MIN_VALUE && d <= Integer.MAX_VALUE) {
            return d.intValue();
        }
        return node;
    }
}
