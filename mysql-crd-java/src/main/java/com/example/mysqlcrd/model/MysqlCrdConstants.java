package com.example.mysqlcrd.model;

import java.util.List;

/**
 * Schema constants and validation bounds for the MySQL Custom Resource Definition.
 */
public final class MysqlCrdConstants {

    public static final String CRD_API_VERSION = "apiextensions.k8s.io/v1";
    public static final String CRD_KIND = "CustomResourceDefinition";
    public static final String SCOPE_NAMESPACED = "Namespaced";

    public static final String TYPE_OBJECT = "object";
    public static final String TYPE_STRING = "string";
    public static final String TYPE_INTEGER = "integer";
    public static final String TYPE_NUMBER = "number";

    public static final String FIELD_SPEC = "spec";
    public static final String FIELD_STATUS = "status";
    public static final String FIELD_MYSQL_VERSION = "mysql-version";
    public static final String FIELD_MYSQL_DB_ENCODING = "mysql-db-encoding";
    public static final String FIELD_CLUSTER_SIZE = "cluster-size";
    public static final String FIELD_AUTOSCALING = "autoscaling";
    public static final String FIELD_AUTOSCALING_BY = "by";
    public static final String FIELD_SCALE_OUT = "scale-out";
    public static final String FIELD_SCALE_IN = "scale-in";
    public static final String FIELD_RESOURCE_LIMITS = "resource-limits";
    public static final String FIELD_CPU = "CPU";
    public static final String FIELD_RAM = "RAM";
    public static final String FIELD_DISK = "Disk";
    public static final String FIELD_PHASE = "phase";

    public static final int DEFAULT_CLUSTER_SIZE = 3;
    public static final Double MIN_CLUSTER_SIZE = 1.0;
    public static final Double MAX_CLUSTER_SIZE = 7.0;
    public static final Double MIN_SCALE_RATIO = 0.0;
    public static final Double MAX_SCALE_RATIO = 1.0;
    public static final Double MIN_CPU_CORES = 1.0;

    public static final List<String> ALLOWED_ENCODINGS = List.of("utf8", "swe7", "ascii", "cp932");
    public static final List<String> ALLOWED_AUTOSCALING_METRICS = List.of("IO", "CPU", "RAM", "Storage");

    public static final String PRINTER_COLUMN_CLUSTER_SIZE = "ClusterSize";
    public static final String PRINTER_COLUMN_CLUSTER_SIZE_DESC = "Size of a MySQL cluster";
    public static final String SPEC_CLUSTER_SIZE_PATH = ".spec.cluster-size";
    public static final String STATUS_CLUSTER_SIZE_PATH = ".status.cluster-size";

    public static final String CRD_YAML_FILE = "mysql-crd.yaml";
    public static final String CRD_JSON_FILE = "mysql-crd.json";

    public static final String EVENT_ADD = "ADD";
    public static final String EVENT_UPDATE = "UPDATE";
    public static final String EVENT_DELETE = "DELETE";
    public static final String PHASE_RECONCILED = "Reconciled";

    private MysqlCrdConstants() {
        // Utility constants class
    }
}
