package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.model.MysqlCrdConstants;
import com.example.mysqlcrd.service.MysqlWorkloadReconcilerService;
import io.kubernetes.client.custom.IntOrString;
import io.kubernetes.client.custom.Quantity;
import io.kubernetes.client.custom.V1Patch;
import io.kubernetes.client.openapi.ApiClient;
import io.kubernetes.client.openapi.ApiException;
import io.kubernetes.client.openapi.apis.AppsV1Api;
import io.kubernetes.client.openapi.apis.CoreV1Api;
import io.kubernetes.client.openapi.models.V1Container;
import io.kubernetes.client.openapi.models.V1ContainerBuilder;
import io.kubernetes.client.openapi.models.V1ContainerPortBuilder;
import io.kubernetes.client.openapi.models.V1EnvVarBuilder;
import io.kubernetes.client.openapi.models.V1ObjectMeta;
import io.kubernetes.client.openapi.models.V1ObjectMetaBuilder;
import io.kubernetes.client.openapi.models.V1OwnerReference;
import io.kubernetes.client.openapi.models.V1OwnerReferenceBuilder;
import io.kubernetes.client.openapi.models.V1PersistentVolumeClaim;
import io.kubernetes.client.openapi.models.V1PersistentVolumeClaimBuilder;
import io.kubernetes.client.openapi.models.V1Probe;
import io.kubernetes.client.openapi.models.V1ProbeBuilder;
import io.kubernetes.client.openapi.models.V1ResourceRequirementsBuilder;
import io.kubernetes.client.openapi.models.V1Secret;
import io.kubernetes.client.openapi.models.V1SecretBuilder;
import io.kubernetes.client.openapi.models.V1Service;
import io.kubernetes.client.openapi.models.V1ServiceBuilder;
import io.kubernetes.client.openapi.models.V1ServicePortBuilder;
import io.kubernetes.client.openapi.models.V1StatefulSet;
import io.kubernetes.client.openapi.models.V1StatefulSetBuilder;
import io.kubernetes.client.openapi.models.V1VolumeMountBuilder;
import io.kubernetes.client.util.PatchUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reconciles a {@code Secret}, headless {@code Service}, client {@code Service}, and
 * {@code StatefulSet} for every {@code MySQL} custom resource.
 *
 * <p>Uses a {@code StatefulSet} instead of a plain {@code Deployment} because databases
 * require stable pod identities ({@code <name>-0}, {@code <name>-1}, ...), ordered startup,
 * and persistent per-pod volumes.</p>
 */
@Service
public class MysqlWorkloadReconcilerServiceImpl implements MysqlWorkloadReconcilerService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MysqlWorkloadReconcilerServiceImpl.class);

    private static final int MYSQL_PORT = 3306;
    private static final int PASSWORD_BYTES = 18;
    private static final int PROBE_INITIAL_DELAY_SECONDS = 30;
    private static final int PROBE_PERIOD_SECONDS = 15;
    private static final String DEFAULT_MYSQL_VERSION = "8.0";
    private static final String CONTAINER_NAME = "mysql";
    private static final String PORT_NAME = "mysql";
    private static final String VOLUME_NAME = "data";
    private static final String DATA_MOUNT_PATH = "/var/lib/mysql";
    private static final String SECRET_KEY_ROOT_PASSWORD = "root-password";
    private static final String ENV_MYSQL_ROOT_PASSWORD = "MYSQL_ROOT_PASSWORD";
    private static final String LABEL_APP_NAME = "app.kubernetes.io/name";
    private static final String LABEL_APP_INSTANCE = "app.kubernetes.io/instance";
    private static final String LABEL_MANAGED_BY = "app.kubernetes.io/managed-by";
    private static final String MANAGED_BY_VALUE = "mysql-crd-operator";
    private static final String CHARSET_UTF8 = "utf8";
    private static final String CHARSET_UTF8MB4 = "utf8mb4";
    private static final String COLLATION_UTF8MB4 = "utf8mb4_unicode_ci";
    private static final String SERVICE_CLUSTER_IP_NONE = "None";
    private static final String ACCESS_MODE_RWO = "ReadWriteOnce";
    private static final String SECRET_SUFFIX = "-auth";
    private static final String HEADLESS_SUFFIX = "-headless";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final MysqlCrdProperties properties;

    public MysqlWorkloadReconcilerServiceImpl(MysqlCrdProperties properties) {
        this.properties = properties;
    }

    @Override
    @SuppressWarnings("unchecked")
    public String reconcile(ApiClient client, Map<String, Object> resource) {
        Map<String, Object> metadata = (Map<String, Object>) resource.getOrDefault("metadata", Map.of());
        Map<String, Object> spec = (Map<String, Object>) resource.getOrDefault(MysqlCrdConstants.FIELD_SPEC, Map.of());

        String name = String.valueOf(metadata.get("name"));
        String namespace = String.valueOf(metadata.getOrDefault("namespace", properties.getController().getNamespace()));
        String uid = metadata.get("uid") != null ? String.valueOf(metadata.get("uid")) : null;
        String apiVersion = String.valueOf(resource.getOrDefault("apiVersion",
                properties.getGroup().toLowerCase(Locale.ROOT) + "/" + properties.getVersion()));
        String kind = String.valueOf(resource.getOrDefault("kind", properties.getKind()));

        int replicas = extractInt(spec.get(MysqlCrdConstants.FIELD_CLUSTER_SIZE), MysqlCrdConstants.DEFAULT_CLUSTER_SIZE);
        String mysqlVersion = spec.get(MysqlCrdConstants.FIELD_MYSQL_VERSION) != null
                ? String.valueOf(spec.get(MysqlCrdConstants.FIELD_MYSQL_VERSION))
                : DEFAULT_MYSQL_VERSION;
        String image = "mysql:" + mysqlVersion;
        String encoding = spec.get(MysqlCrdConstants.FIELD_MYSQL_DB_ENCODING) != null
                ? String.valueOf(spec.get(MysqlCrdConstants.FIELD_MYSQL_DB_ENCODING))
                : null;
        Map<String, Object> limits = (Map<String, Object>) spec.getOrDefault(MysqlCrdConstants.FIELD_RESOURCE_LIMITS, Map.of());

        V1OwnerReference owner = new V1OwnerReferenceBuilder()
                .withApiVersion(apiVersion)
                .withKind(kind)
                .withName(name)
                .withUid(uid)
                .withController(true)
                .withBlockOwnerDeletion(true)
                .build();

        Map<String, String> labels = Map.of(
                LABEL_APP_NAME, "mysql",
                LABEL_APP_INSTANCE, name,
                LABEL_MANAGED_BY, MANAGED_BY_VALUE);
        Map<String, String> selectorLabels = Map.of(
                LABEL_APP_NAME, "mysql",
                LABEL_APP_INSTANCE, name);

        CoreV1Api coreApi = new CoreV1Api(client);
        AppsV1Api appsApi = new AppsV1Api(client);

        String secretName = name + SECRET_SUFFIX;
        String headlessServiceName = name + HEADLESS_SUFFIX;

        ensureAuthSecret(coreApi, namespace, secretName, owner, labels);
        ensureHeadlessService(coreApi, namespace, headlessServiceName, owner, labels, selectorLabels);
        ensureClientService(coreApi, namespace, name, owner, labels, selectorLabels);
        ensureStatefulSet(appsApi, client, namespace, name, headlessServiceName, secretName,
                image, replicas, encoding, limits, owner, labels, selectorLabels);

        return String.format("StatefulSet=%s (replicas=%d, image=%s), Services=[%s, %s (%s)], Secret=%s",
                name, replicas, image, headlessServiceName, name, properties.getWorkload().getServiceType(), secretName);
    }

    private void ensureAuthSecret(
            CoreV1Api coreApi,
            String namespace,
            String secretName,
            V1OwnerReference owner,
            Map<String, String> labels) {
        try {
            coreApi.readNamespacedSecret(secretName, namespace).execute();
            LOGGER.debug("Secret {}/{} already exists; preserving existing password", namespace, secretName);
            return;
        } catch (ApiException ex) {
            if (ex.getCode() != HttpURLConnection.HTTP_NOT_FOUND) {
                throw new IllegalStateException("Failed checking Secret " + namespace + "/" + secretName, ex);
            }
        }

        byte[] randomBytes = new byte[PASSWORD_BYTES];
        SECURE_RANDOM.nextBytes(randomBytes);
        String password = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);

        V1Secret secret = new V1SecretBuilder()
                .withMetadata(buildMeta(secretName, namespace, owner, labels))
                .withType("Opaque")
                .addToData(SECRET_KEY_ROOT_PASSWORD, password.getBytes(StandardCharsets.UTF_8))
                .build();

        try {
            coreApi.createNamespacedSecret(namespace, secret).execute();
            LOGGER.info("Created Secret {}/{} with generated MySQL root password", namespace, secretName);
        } catch (ApiException ex) {
            if (ex.getCode() != HttpURLConnection.HTTP_CONFLICT) {
                throw new IllegalStateException("Failed creating Secret " + namespace + "/" + secretName, ex);
            }
        }
    }

    private void ensureHeadlessService(
            CoreV1Api coreApi,
            String namespace,
            String serviceName,
            V1OwnerReference owner,
            Map<String, String> labels,
            Map<String, String> selectorLabels) {
        V1Service headless = new V1ServiceBuilder()
                .withMetadata(buildMeta(serviceName, namespace, owner, labels))
                .withNewSpec()
                    .withClusterIP(SERVICE_CLUSTER_IP_NONE)
                    .withSelector(selectorLabels)
                    .withPorts(new V1ServicePortBuilder()
                            .withName(PORT_NAME)
                            .withPort(MYSQL_PORT)
                            .withTargetPort(new IntOrString(MYSQL_PORT))
                            .build())
                .endSpec()
                .build();
        createOrIgnoreConflict(coreApi, namespace, serviceName, headless, "headless Service");
    }

    private void ensureClientService(
            CoreV1Api coreApi,
            String namespace,
            String serviceName,
            V1OwnerReference owner,
            Map<String, String> labels,
            Map<String, String> selectorLabels) {
        String serviceType = properties.getWorkload().getServiceType();
        V1Service service = new V1ServiceBuilder()
                .withMetadata(buildMeta(serviceName, namespace, owner, labels))
                .withNewSpec()
                    .withType(serviceType)
                    .withSelector(selectorLabels)
                    .withPorts(new V1ServicePortBuilder()
                            .withName(PORT_NAME)
                            .withPort(MYSQL_PORT)
                            .withTargetPort(new IntOrString(MYSQL_PORT))
                            .build())
                .endSpec()
                .build();
        createOrIgnoreConflict(coreApi, namespace, serviceName, service, "client Service (" + serviceType + ")");
    }

    private void createOrIgnoreConflict(
            CoreV1Api coreApi,
            String namespace,
            String serviceName,
            V1Service service,
            String description) {
        try {
            coreApi.createNamespacedService(namespace, service).execute();
            LOGGER.info("Created {} {}/{}", description, namespace, serviceName);
        } catch (ApiException ex) {
            if (ex.getCode() == HttpURLConnection.HTTP_CONFLICT) {
                LOGGER.debug("{} {}/{} already exists", description, namespace, serviceName);
            } else {
                throw new IllegalStateException("Failed creating " + description + " " + namespace + "/" + serviceName, ex);
            }
        }
    }

    private void ensureStatefulSet(
            AppsV1Api appsApi,
            ApiClient client,
            String namespace,
            String name,
            String headlessServiceName,
            String secretName,
            String image,
            int replicas,
            String encoding,
            Map<String, Object> limits,
            V1OwnerReference owner,
            Map<String, String> labels,
            Map<String, String> selectorLabels) {
        String storageSize = limits.get(MysqlCrdConstants.FIELD_DISK) != null
                ? normalizeQuantity(String.valueOf(limits.get(MysqlCrdConstants.FIELD_DISK)))
                : properties.getWorkload().getDefaultStorageSize();

        V1Container container = buildMysqlContainer(image, secretName, encoding, limits);

        V1PersistentVolumeClaim pvcTemplate = new V1PersistentVolumeClaimBuilder()
                .withNewMetadata()
                    .withName(VOLUME_NAME)
                .endMetadata()
                .withNewSpec()
                    .withAccessModes(ACCESS_MODE_RWO)
                    .withNewResources()
                        .addToRequests("storage", Quantity.fromString(storageSize))
                    .endResources()
                .endSpec()
                .build();

        V1StatefulSet statefulSet = new V1StatefulSetBuilder()
                .withMetadata(buildMeta(name, namespace, owner, labels))
                .withNewSpec()
                    .withServiceName(headlessServiceName)
                    .withReplicas(replicas)
                    .withNewSelector()
                        .withMatchLabels(selectorLabels)
                    .endSelector()
                    .withNewTemplate()
                        .withNewMetadata()
                            .withLabels(labels)
                        .endMetadata()
                        .withNewSpec()
                            .withContainers(container)
                        .endSpec()
                    .endTemplate()
                    .withVolumeClaimTemplates(pvcTemplate)
                .endSpec()
                .build();

        try {
            appsApi.createNamespacedStatefulSet(namespace, statefulSet).execute();
            LOGGER.info("Created StatefulSet {}/{} (replicas={}, image={}, storage={})",
                    namespace, name, replicas, image, storageSize);
        } catch (ApiException ex) {
            if (ex.getCode() != HttpURLConnection.HTTP_CONFLICT) {
                throw new IllegalStateException("Failed creating StatefulSet " + namespace + "/" + name, ex);
            }
            patchStatefulSet(appsApi, client, namespace, name, image, replicas);
        }
    }

    private void patchStatefulSet(
            AppsV1Api appsApi,
            ApiClient client,
            String namespace,
            String name,
            String image,
            int replicas) {
        // Patch only mutable fields (replicas, container image) because volumeClaimTemplates are immutable
        String patchJson = String.format(
                "{\"spec\":{\"replicas\":%d,\"template\":{\"spec\":{\"containers\":[{\"name\":\"%s\",\"image\":\"%s\"}]}}}}",
                replicas,
                CONTAINER_NAME,
                image);
        try {
            PatchUtils.patch(
                    V1StatefulSet.class,
                    () -> appsApi.patchNamespacedStatefulSet(name, namespace, new V1Patch(patchJson))
                            .buildCall(null),
                    V1Patch.PATCH_FORMAT_STRATEGIC_MERGE_PATCH,
                    client);
            LOGGER.info("Reconciled existing StatefulSet {}/{} (replicas={}, image={})",
                    namespace, name, replicas, image);
        } catch (ApiException ex) {
            throw new IllegalStateException("Failed patching StatefulSet " + namespace + "/" + name, ex);
        }
    }

    private V1Container buildMysqlContainer(
            String image,
            String secretName,
            String encoding,
            Map<String, Object> limits) {
        Map<String, Quantity> requests = new LinkedHashMap<>();
        requests.put("cpu", Quantity.fromString(properties.getWorkload().getDefaultCpuRequest()));
        requests.put("memory", Quantity.fromString(properties.getWorkload().getDefaultMemoryRequest()));

        Map<String, Quantity> limitMap = new LinkedHashMap<>();
        if (limits.get(MysqlCrdConstants.FIELD_CPU) != null) {
            limitMap.put("cpu", Quantity.fromString(stripDecimal(String.valueOf(limits.get(MysqlCrdConstants.FIELD_CPU)))));
        }
        if (limits.get(MysqlCrdConstants.FIELD_RAM) != null) {
            limitMap.put("memory", Quantity.fromString(normalizeQuantity(String.valueOf(limits.get(MysqlCrdConstants.FIELD_RAM)))));
        }

        V1Probe tcpProbe = new V1ProbeBuilder()
                .withNewTcpSocket()
                    .withPort(new IntOrString(MYSQL_PORT))
                .endTcpSocket()
                .withInitialDelaySeconds(PROBE_INITIAL_DELAY_SECONDS)
                .withPeriodSeconds(PROBE_PERIOD_SECONDS)
                .build();

        V1ContainerBuilder builder = new V1ContainerBuilder()
                .withName(CONTAINER_NAME)
                .withImage(image)
                .withPorts(new V1ContainerPortBuilder()
                        .withName(PORT_NAME)
                        .withContainerPort(MYSQL_PORT)
                        .build())
                .withEnv(new V1EnvVarBuilder()
                        .withName(ENV_MYSQL_ROOT_PASSWORD)
                        .withNewValueFrom()
                            .withNewSecretKeyRef()
                                .withName(secretName)
                                .withKey(SECRET_KEY_ROOT_PASSWORD)
                            .endSecretKeyRef()
                        .endValueFrom()
                        .build())
                .withVolumeMounts(new V1VolumeMountBuilder()
                        .withName(VOLUME_NAME)
                        .withMountPath(DATA_MOUNT_PATH)
                        .build())
                .withResources(new V1ResourceRequirementsBuilder()
                        .withRequests(requests)
                        .withLimits(limitMap)
                        .build())
                .withReadinessProbe(tcpProbe)
                .withLivenessProbe(tcpProbe);

        if (encoding != null && !encoding.isBlank()) {
            if (CHARSET_UTF8.equalsIgnoreCase(encoding)) {
                builder.withArgs(
                        "--character-set-server=" + CHARSET_UTF8MB4,
                        "--collation-server=" + COLLATION_UTF8MB4);
            } else {
                builder.withArgs("--character-set-server=" + encoding);
            }
        }
        return builder.build();
    }

    private V1ObjectMeta buildMeta(
            String name,
            String namespace,
            V1OwnerReference owner,
            Map<String, String> labels) {
        return new V1ObjectMetaBuilder()
                .withName(name)
                .withNamespace(namespace)
                .withLabels(labels)
                .withOwnerReferences(owner)
                .build();
    }

    String normalizeQuantity(String raw) {
        return raw.trim();
    }

    private String stripDecimal(String raw) {
        return raw.endsWith(".0") ? raw.substring(0, raw.length() - 2) : raw;
    }

    private int extractInt(Object value, int fallback) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return fallback;
    }
}
