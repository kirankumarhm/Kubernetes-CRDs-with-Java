package com.example.mysqlcrd.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Type-safe configuration properties controlling CRD metadata, manifest export,
 * and optional runtime controller execution.
 */
@Validated
@ConfigurationProperties(prefix = "mysql-crd")
public class MysqlCrdProperties {

    @NotBlank
    private String group = "database.hinlam.io";

    @NotBlank
    private String version = "v1alpha1";

    @NotBlank
    private String kind = "MySQL";

    @NotBlank
    private String shortName = "ms";

    @NotEmpty
    private List<@NotBlank String> categories = List.of("hinlamdb", "all");

    @NotBlank
    private String outputDir = "generated";

    private boolean exportEnabled = true;

    @Valid
    private ControllerProperties controller = new ControllerProperties();

    @Valid
    private WorkloadProperties workload = new WorkloadProperties();

    public String getGroup() {
        return group;
    }

    public void setGroup(String group) {
        this.group = group;
    }

    public String getVersion() {
        return version;
    }

    public void setVersion(String version) {
        this.version = version;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getShortName() {
        return shortName;
    }

    public void setShortName(String shortName) {
        this.shortName = shortName;
    }

    public List<String> getCategories() {
        return categories;
    }

    public void setCategories(List<String> categories) {
        this.categories = categories;
    }

    public String getOutputDir() {
        return outputDir;
    }

    public void setOutputDir(String outputDir) {
        this.outputDir = outputDir;
    }

    public boolean isExportEnabled() {
        return exportEnabled;
    }

    public void setExportEnabled(boolean exportEnabled) {
        this.exportEnabled = exportEnabled;
    }

    public ControllerProperties getController() {
        return controller;
    }

    public void setController(ControllerProperties controller) {
        this.controller = controller;
    }

    public WorkloadProperties getWorkload() {
        return workload;
    }

    public void setWorkload(WorkloadProperties workload) {
        this.workload = workload;
    }

    /**
     * Configuration for the live Kubernetes watch/reconcile controller.
     */
    public static class ControllerProperties {

        private boolean enabled = false;

        @NotBlank
        private String namespace = "default";

        @Positive
        private long resyncPeriodMs = 30_000L;

        @Positive
        private long initialBackoffMs = 1_000L;

        @Positive
        private long maxBackoffMs = 30_000L;

        private boolean updateStatus = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getNamespace() {
            return namespace;
        }

        public void setNamespace(String namespace) {
            this.namespace = namespace;
        }

        public long getResyncPeriodMs() {
            return resyncPeriodMs;
        }

        public void setResyncPeriodMs(long resyncPeriodMs) {
            this.resyncPeriodMs = resyncPeriodMs;
        }

        public long getInitialBackoffMs() {
            return initialBackoffMs;
        }

        public void setInitialBackoffMs(long initialBackoffMs) {
            this.initialBackoffMs = initialBackoffMs;
        }

        public long getMaxBackoffMs() {
            return maxBackoffMs;
        }

        public void setMaxBackoffMs(long maxBackoffMs) {
            this.maxBackoffMs = maxBackoffMs;
        }

        public boolean isUpdateStatus() {
            return updateStatus;
        }

        public void setUpdateStatus(boolean updateStatus) {
            this.updateStatus = updateStatus;
        }
    }

    /**
     * Configuration for provisioned MySQL workload resources (StatefulSet, Services, Secret).
     */
    public static class WorkloadProperties {

        private boolean enabled = true;

        @NotBlank
        private String serviceType = "ClusterIP";

        @NotBlank
        private String defaultStorageSize = "1Gi";

        @NotBlank
        private String defaultCpuRequest = "100m";

        @NotBlank
        private String defaultMemoryRequest = "512Mi";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getServiceType() {
            return serviceType;
        }

        public void setServiceType(String serviceType) {
            this.serviceType = serviceType;
        }

        public String getDefaultStorageSize() {
            return defaultStorageSize;
        }

        public void setDefaultStorageSize(String defaultStorageSize) {
            this.defaultStorageSize = defaultStorageSize;
        }

        public String getDefaultCpuRequest() {
            return defaultCpuRequest;
        }

        public void setDefaultCpuRequest(String defaultCpuRequest) {
            this.defaultCpuRequest = defaultCpuRequest;
        }

        public String getDefaultMemoryRequest() {
            return defaultMemoryRequest;
        }

        public void setDefaultMemoryRequest(String defaultMemoryRequest) {
            this.defaultMemoryRequest = defaultMemoryRequest;
        }
    }
}
