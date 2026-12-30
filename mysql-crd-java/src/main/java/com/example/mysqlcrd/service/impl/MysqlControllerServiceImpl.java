package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.model.MysqlCrdConstants;
import com.example.mysqlcrd.service.MysqlControllerService;
import com.example.mysqlcrd.service.MysqlWorkloadReconcilerService;
import com.google.gson.reflect.TypeToken;
import io.kubernetes.client.custom.V1Patch;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.Configuration;
import io.kubernetes.client.openapi.apis.CustomObjectsApi;
import io.kubernetes.client.util.Config;
import io.kubernetes.client.util.PatchUtils;
import io.kubernetes.client.util.Watch;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Production-structured Kubernetes controller that watches {@code MySQL} custom resources
 * on a managed background thread with automatic reconnection (exponential backoff),
 * graceful shutdown, MDC correlation logging, Micrometer metrics, and status patching.
 */
@Service
public class MysqlControllerServiceImpl implements MysqlControllerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MysqlControllerServiceImpl.class);

    private static final int WATCH_READ_TIMEOUT_MINUTES = 5;
    private static final int BACKOFF_MULTIPLIER = 2;
    private static final int SHUTDOWN_TIMEOUT_SECONDS = 5;
    private static final String WORKER_THREAD_NAME = "mysql-crd-watcher";
    private static final String METRIC_EVENTS_TOTAL = "mysql.crd.events.total";
    private static final String METRIC_RECONNECTS_TOTAL = "mysql.crd.watch.reconnects.total";
    private static final String METRIC_STATUS_UPDATES_TOTAL = "mysql.crd.status.updates.total";
    private static final String MDC_CORRELATION_ID = "correlationId";
    private static final String MDC_RESOURCE = "mysqlResource";
    private static final String MDC_EVENT = "eventType";

    private static final String EVENT_ADDED = "ADDED";
    private static final String EVENT_MODIFIED = "MODIFIED";
    private static final String EVENT_DELETED = "DELETED";
    private static final String EVENT_BOOKMARK = "BOOKMARK";
    private static final String EVENT_ERROR = "ERROR";

    private final MysqlCrdProperties properties;
    private final MysqlWorkloadReconcilerService workloadReconciler;
    private final MeterRegistry meterRegistry;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean watching = new AtomicBoolean(false);
    private final AtomicReference<Instant> lastEventTimestamp = new AtomicReference<>();
    private final AtomicReference<String> lastError = new AtomicReference<>();
    private final AtomicReference<Watch<Object>> activeWatch = new AtomicReference<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, WORKER_THREAD_NAME);
        thread.setDaemon(true);
        return thread;
    });

    /**
     * Creates the controller service.
     *
     * @param properties         CRD and controller configuration properties
     * @param workloadReconciler reconciler managing Secret, Services, and StatefulSet
     * @param meterRegistry      Micrometer registry for Prometheus metrics
     */
    public MysqlControllerServiceImpl(
            MysqlCrdProperties properties,
            MysqlWorkloadReconcilerService workloadReconciler,
            MeterRegistry meterRegistry) {
        this.properties = properties;
        this.workloadReconciler = workloadReconciler;
        this.meterRegistry = meterRegistry;
    }

    @Override
    public void startWatching() {
        if (!running.compareAndSet(false, true)) {
            LOGGER.warn("Controller watch loop is already running");
            return;
        }
        executor.submit(this::runWatchLoop);
    }

    @Override
    @PreDestroy
    public void stopWatching() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        LOGGER.info("Shutting down MySQL controller watch loop gracefully...");
        watching.set(false);
        Watch<Object> watch = activeWatch.getAndSet(null);
        if (watch != null) {
            try {
                watch.close();
            } catch (IOException ex) {
                LOGGER.debug("Ignoring error while closing watch stream during shutdown", ex);
            }
        }
        executor.shutdownNow();
        try {
            if (!executor.awaitTermination(SHUTDOWN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                LOGGER.warn("Watcher thread did not terminate within {}s", SHUTDOWN_TIMEOUT_SECONDS);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        LOGGER.info("MySQL controller watch loop stopped");
    }

    @Override
    public boolean isWatching() {
        return watching.get();
    }

    @Override
    public Instant getLastEventTimestamp() {
        return lastEventTimestamp.get();
    }

    @Override
    public String getLastError() {
        return lastError.get();
    }

    @SuppressWarnings("unchecked")
    private void runWatchLoop() {
        String group = properties.getGroup().toLowerCase(Locale.ROOT);
        String version = properties.getVersion();
        String plural = properties.getKind().toLowerCase(Locale.ROOT) + "s";
        String namespace = properties.getController().getNamespace();

        long backoffMs = properties.getController().getInitialBackoffMs();
        long maxBackoffMs = properties.getController().getMaxBackoffMs();

        while (running.get() && !Thread.currentThread().isInterrupted()) {
            try {
                LOGGER.info("Initializing Kubernetes client for {}/{} ({}) in namespace '{}' (readTimeout={}m)...",
                        group, version, plural, namespace, WATCH_READ_TIMEOUT_MINUTES);

                ApiClient client = Config.defaultClient();
                client.setHttpClient(client.getHttpClient().newBuilder()
                        .readTimeout(WATCH_READ_TIMEOUT_MINUTES, TimeUnit.MINUTES)
                        .build());
                Configuration.setDefaultApiClient(client);

                LOGGER.info("Connected to Kubernetes API server at {}", client.getBasePath());

                CustomObjectsApi customObjectsApi = new CustomObjectsApi(client);
                try (Watch<Object> watch = Watch.createWatch(
                        client,
                        customObjectsApi.listNamespacedCustomObject(group, version, namespace, plural)
                                .watch(true)
                                .buildCall(null),
                        new TypeToken<Watch.Response<Object>>() {
                        }.getType())) {
                    activeWatch.set(watch);
                    watching.set(true);
                    lastError.set(null);
                    backoffMs = properties.getController().getInitialBackoffMs();
                    LOGGER.info("Controller is watching MySQL resources in namespace '{}'. Waiting for events...", namespace);

                    for (Watch.Response<Object> event : watch) {
                        if (!running.get()) {
                            break;
                        }
                        if (event == null) {
                            LOGGER.debug("Received null watch event; skipping");
                            continue;
                        }
                        if (event.object instanceof Map<?, ?> resource) {
                            handleEvent(customObjectsApi, group, version, plural, event.type, (Map<String, Object>) resource);
                        } else if (EVENT_ERROR.equalsIgnoreCase(event.type)) {
                            String message = String.valueOf(event.status);
                            lastError.set(message);
                            meterRegistry.counter(METRIC_EVENTS_TOTAL, "type", EVENT_ERROR).increment();
                            LOGGER.error("[{}] Watch returned error status: {}", EVENT_ERROR, message);
                        } else {
                            LOGGER.warn("[{}] Ignored unexpected watch payload type: {}",
                                    event.type, event.object != null ? event.object.getClass().getName() : "null");
                        }
                    }
                    LOGGER.info("Watch stream closed for {}/{} ({}); reconnecting...", group, version, plural);
                } finally {
                    activeWatch.set(null);
                    watching.set(false);
                }
            } catch (ApiException ex) {
                watching.set(false);
                lastError.set("HTTP " + ex.getCode() + ": " + ex.getResponseBody());
                LOGGER.error("Kubernetes API error while watching {}/{} ({}) in namespace '{}' (code={}): {}",
                        group, version, plural, namespace, ex.getCode(), ex.getResponseBody());
            } catch (Exception ex) {
                watching.set(false);
                if (!running.get()) {
                    break;
                }
                lastError.set(ex.getMessage());
                LOGGER.error("Unexpected error in watch loop for {}/{} ({}): {}",
                        group, version, plural, ex.getMessage(), ex);
            }

            if (running.get()) {
                meterRegistry.counter(METRIC_RECONNECTS_TOTAL).increment();
                sleepQuietly(backoffMs);
                backoffMs = Math.min(backoffMs * BACKOFF_MULTIPLIER, maxBackoffMs);
            }
        }
    }

    @SuppressWarnings("unchecked")
    void handleEvent(
            CustomObjectsApi customObjectsApi,
            String group,
            String version,
            String plural,
            String eventType,
            Map<String, Object> resource) {
        Map<String, Object> metadata = (Map<String, Object>) resource.getOrDefault("metadata", Map.of());
        Map<String, Object> spec = (Map<String, Object>) resource.getOrDefault(MysqlCrdConstants.FIELD_SPEC, Map.of());
        Map<String, Object> status = (Map<String, Object>) resource.getOrDefault(MysqlCrdConstants.FIELD_STATUS, Map.of());

        String name = String.valueOf(metadata.getOrDefault("name", "unknown"));
        String namespace = String.valueOf(metadata.getOrDefault("namespace", "default"));
        String resourceVersion = String.valueOf(metadata.getOrDefault("resourceVersion", "n/a"));

        MDC.put(MDC_CORRELATION_ID, UUID.randomUUID().toString());
        MDC.put(MDC_RESOURCE, namespace + "/" + name);
        MDC.put(MDC_EVENT, eventType);

        try {
            lastEventTimestamp.set(Instant.now());

            if (EVENT_BOOKMARK.equalsIgnoreCase(eventType)) {
                LOGGER.debug("[{}] Watch bookmark updated (resourceVersion={})", EVENT_BOOKMARK, resourceVersion);
                return;
            }

            if (EVENT_ERROR.equalsIgnoreCase(eventType)) {
                lastError.set("Error event for " + namespace + "/" + name);
                meterRegistry.counter(METRIC_EVENTS_TOTAL, "type", EVENT_ERROR).increment();
                LOGGER.error("[{}] Error event for MySQL {}/{} (resourceVersion={}): {}",
                        EVENT_ERROR, namespace, name, resourceVersion, resource);
                return;
            }

            if (MysqlCrdConstants.EVENT_DELETE.equalsIgnoreCase(eventType) || EVENT_DELETED.equalsIgnoreCase(eventType)) {
                meterRegistry.counter(METRIC_EVENTS_TOTAL, "type", EVENT_DELETED).increment();
                LOGGER.info("[{}] MySQL {}/{} deleted (resourceVersion={})",
                        MysqlCrdConstants.EVENT_DELETE, namespace, name, resourceVersion);
                return;
            }

            String action = EVENT_ADDED.equalsIgnoreCase(eventType)
                    ? MysqlCrdConstants.EVENT_ADD
                    : EVENT_MODIFIED.equalsIgnoreCase(eventType) ? MysqlCrdConstants.EVENT_UPDATE : eventType;

            Object mysqlVersion = spec.get(MysqlCrdConstants.FIELD_MYSQL_VERSION);
            Object encoding = spec.get(MysqlCrdConstants.FIELD_MYSQL_DB_ENCODING);
            int desiredClusterSize = extractInt(
                    spec.get(MysqlCrdConstants.FIELD_CLUSTER_SIZE),
                    MysqlCrdConstants.DEFAULT_CLUSTER_SIZE);
            Object autoscaling = spec.get(MysqlCrdConstants.FIELD_AUTOSCALING);
            Object resourceLimits = spec.get(MysqlCrdConstants.FIELD_RESOURCE_LIMITS);

            boolean statusUpdated = false;
            String workloadSummary = "disabled";
            if (properties.getWorkload().isEnabled()) {
                workloadSummary = workloadReconciler.reconcile(customObjectsApi.getApiClient(), resource);
            }

            if (properties.getController().isUpdateStatus()
                    && needsStatusUpdate(status, desiredClusterSize)) {
                patchStatus(customObjectsApi, group, version, namespace, plural, name, desiredClusterSize);
                statusUpdated = true;
            }

            meterRegistry.counter(METRIC_EVENTS_TOTAL, "type", action).increment();
            LOGGER.info("[{}] Handled MySQL {}/{} (resourceVersion={}) -> version={}, encoding={}, cluster-size={}, autoscaling={}, resource-limits={}, statusUpdated={}, workload=[{}]",
                    action, namespace, name, resourceVersion, mysqlVersion, encoding, desiredClusterSize,
                    autoscaling, resourceLimits, statusUpdated, workloadSummary);
        } finally {
            MDC.clear();
        }
    }

    private boolean needsStatusUpdate(Map<String, Object> status, int desiredClusterSize) {
        Object phase = status.get(MysqlCrdConstants.FIELD_PHASE);
        int currentSize = extractInt(status.get(MysqlCrdConstants.FIELD_CLUSTER_SIZE), -1);
        return !MysqlCrdConstants.PHASE_RECONCILED.equals(phase) || currentSize != desiredClusterSize;
    }

    private void patchStatus(
            CustomObjectsApi customObjectsApi,
            String group,
            String version,
            String namespace,
            String plural,
            String name,
            int clusterSize) {
        String patchJson = String.format(
                "{\"status\":{\"cluster-size\":%d,\"phase\":\"%s\"}}",
                clusterSize,
                MysqlCrdConstants.PHASE_RECONCILED);
        try {
            PatchUtils.patch(
                    Object.class,
                    () -> customObjectsApi.patchNamespacedCustomObjectStatus(
                                    group, version, namespace, plural, name, new V1Patch(patchJson))
                            .buildCall(null),
                    V1Patch.PATCH_FORMAT_JSON_MERGE_PATCH,
                    customObjectsApi.getApiClient());
            meterRegistry.counter(METRIC_STATUS_UPDATES_TOTAL).increment();
        } catch (ApiException ex) {
            LOGGER.warn("Failed to patch status for MySQL {}/{} (code={}): {}",
                    namespace, name, ex.getCode(), ex.getResponseBody());
        }
    }

    private int extractInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return fallback;
    }

    private void sleepQuietly(long millis) {
        LOGGER.info("Retrying Kubernetes watch connection in {} ms...", millis);
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
