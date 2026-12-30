package com.example.mysqlcrd.runner;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.service.MysqlControllerService;
import com.example.mysqlcrd.service.MysqlCrdBuilderService;
import com.example.mysqlcrd.service.MysqlCrdExportService;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Generates the MySQL CRD manifests on startup (when enabled) and starts the
 * background Kubernetes watch controller when {@code mysql-crd.controller.enabled=true}.
 */
@Component
public class MysqlCrdRunner implements ApplicationRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(MysqlCrdRunner.class);

    private final MysqlCrdProperties properties;
    private final MysqlCrdBuilderService builderService;
    private final MysqlCrdExportService exportService;
    private final MysqlControllerService controllerService;

    public MysqlCrdRunner(
            MysqlCrdProperties properties,
            MysqlCrdBuilderService builderService,
            MysqlCrdExportService exportService,
            MysqlControllerService controllerService) {
        this.properties = properties;
        this.builderService = builderService;
        this.exportService = exportService;
        this.controllerService = controllerService;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (properties.isExportEnabled()) {
            LOGGER.info("Starting MySQL CRD generator (group={}, version={}, kind={}, outputDir={})",
                    properties.getGroup(),
                    properties.getVersion(),
                    properties.getKind(),
                    properties.getOutputDir());

            V1CustomResourceDefinition crd = builderService.buildCrd();
            var exportedFiles = exportService.export(crd);
            LOGGER.info("Successfully generated {} CRD manifest file(s)", exportedFiles.size());
        } else {
            LOGGER.info("CRD file export disabled (mysql-crd.export-enabled=false)");
        }

        if (properties.getController().isEnabled()) {
            LOGGER.info("Controller enabled for namespace '{}'; launching background watcher",
                    properties.getController().getNamespace());
            controllerService.startWatching();
        } else {
            LOGGER.info("Controller disabled (set mysql-crd.controller.enabled=true to watch cluster resources)");
        }
    }
}
