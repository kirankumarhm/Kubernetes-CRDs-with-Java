package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.model.MysqlCrdConstants;
import com.example.mysqlcrd.service.MysqlCrdBuilderService;
import io.kubernetes.client.openapi.models.V1CustomResourceColumnDefinition;
import io.kubernetes.client.openapi.models.V1CustomResourceColumnDefinitionBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionNames;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionNamesBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionSpec;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionSpecBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionVersion;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionVersionBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceSubresourceScale;
import io.kubernetes.client.openapi.models.V1CustomResourceSubresourceScaleBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceSubresources;
import io.kubernetes.client.openapi.models.V1CustomResourceSubresourcesBuilder;
import io.kubernetes.client.openapi.models.V1CustomResourceValidation;
import io.kubernetes.client.openapi.models.V1CustomResourceValidationBuilder;
import io.kubernetes.client.openapi.models.V1JSONSchemaProps;
import io.kubernetes.client.openapi.models.V1JSONSchemaPropsBuilder;
import io.kubernetes.client.openapi.models.V1ObjectMeta;
import io.kubernetes.client.openapi.models.V1ObjectMetaBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Programmatically builds the {@code MySQL} {@link V1CustomResourceDefinition}
 * matching Hin Lam's Kubernetes CRD Java tutorial, modernized for
 * {@code apiextensions.k8s.io/v1}.
 */
@Service
public class MysqlCrdBuilderServiceImpl implements MysqlCrdBuilderService {

    private static final Logger LOGGER = LoggerFactory.getLogger(MysqlCrdBuilderServiceImpl.class);

    private final MysqlCrdProperties properties;

    /**
     * Creates the builder service with configured CRD metadata.
     *
     * @param properties CRD metadata properties
     */
    public MysqlCrdBuilderServiceImpl(MysqlCrdProperties properties) {
        this.properties = properties;
    }

    @Override
    public V1CustomResourceDefinition buildCrd() {
        String group = properties.getGroup().toLowerCase(Locale.ROOT);
        String kind = properties.getKind();
        String singular = kind.toLowerCase(Locale.ROOT);
        String plural = singular + "s";

        V1ObjectMeta metadata = new V1ObjectMetaBuilder()
                .withName(plural + "." + group)
                .build();

        V1CustomResourceDefinitionNames names = new V1CustomResourceDefinitionNamesBuilder()
                .withKind(kind)
                .withSingular(singular)
                .withPlural(plural)
                .withShortNames(properties.getShortName())
                .withCategories(properties.getCategories())
                .build();

        V1CustomResourceColumnDefinition clusterSizeColumn = new V1CustomResourceColumnDefinitionBuilder()
                .withName(MysqlCrdConstants.PRINTER_COLUMN_CLUSTER_SIZE)
                .withType(MysqlCrdConstants.TYPE_INTEGER)
                .withDescription(MysqlCrdConstants.PRINTER_COLUMN_CLUSTER_SIZE_DESC)
                .withJsonPath(MysqlCrdConstants.SPEC_CLUSTER_SIZE_PATH)
                .build();

        V1CustomResourceSubresourceScale scaleSubresource = new V1CustomResourceSubresourceScaleBuilder()
                .withSpecReplicasPath(MysqlCrdConstants.SPEC_CLUSTER_SIZE_PATH)
                .withStatusReplicasPath(MysqlCrdConstants.STATUS_CLUSTER_SIZE_PATH)
                .build();

        V1CustomResourceSubresources subresources = new V1CustomResourceSubresourcesBuilder()
                .withStatus(Collections.emptyMap())
                .withScale(scaleSubresource)
                .build();

        V1CustomResourceDefinitionVersion version = new V1CustomResourceDefinitionVersionBuilder()
                .withName(properties.getVersion())
                .withServed(true)
                .withStorage(true)
                .withAdditionalPrinterColumns(clusterSizeColumn)
                .withSchema(buildValidationSchema())
                .withSubresources(subresources)
                .build();

        V1CustomResourceDefinitionSpec spec = new V1CustomResourceDefinitionSpecBuilder()
                .withGroup(group)
                .withScope(MysqlCrdConstants.SCOPE_NAMESPACED)
                .withNames(names)
                .withVersions(version)
                .build();

        V1CustomResourceDefinition crd = new V1CustomResourceDefinitionBuilder()
                .withApiVersion(MysqlCrdConstants.CRD_API_VERSION)
                .withKind(MysqlCrdConstants.CRD_KIND)
                .withMetadata(metadata)
                .withSpec(spec)
                .build();

        LOGGER.info("Built CRD {} (apiVersion={}, version={}, scope={}, shortName={}, categories={}, clusterSize=[{}-{}, default={}], encodings={}, autoscalingMetrics={})",
                metadata.getName(),
                MysqlCrdConstants.CRD_API_VERSION,
                properties.getVersion(),
                MysqlCrdConstants.SCOPE_NAMESPACED,
                properties.getShortName(),
                properties.getCategories(),
                MysqlCrdConstants.MIN_CLUSTER_SIZE.intValue(),
                MysqlCrdConstants.MAX_CLUSTER_SIZE.intValue(),
                MysqlCrdConstants.DEFAULT_CLUSTER_SIZE,
                MysqlCrdConstants.ALLOWED_ENCODINGS,
                MysqlCrdConstants.ALLOWED_AUTOSCALING_METRICS);
        return crd;
    }

    private V1CustomResourceValidation buildValidationSchema() {
        Map<String, V1JSONSchemaProps> rootProperties = new LinkedHashMap<>();
        rootProperties.put(MysqlCrdConstants.FIELD_SPEC, buildSpecSchema());
        rootProperties.put(MysqlCrdConstants.FIELD_STATUS, buildStatusSchema());

        V1JSONSchemaProps openApiSchema = new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_OBJECT)
                .withDescription("Schema for MySQL custom resource")
                .withProperties(rootProperties)
                .withRequired(List.of(MysqlCrdConstants.FIELD_SPEC))
                .build();

        return new V1CustomResourceValidationBuilder()
                .withOpenAPIV3Schema(openApiSchema)
                .build();
    }

    private V1JSONSchemaProps buildSpecSchema() {
        Map<String, V1JSONSchemaProps> specProperties = new LinkedHashMap<>();
        specProperties.put(MysqlCrdConstants.FIELD_MYSQL_VERSION,
                new V1JSONSchemaPropsBuilder().withType(MysqlCrdConstants.TYPE_NUMBER).build());
        specProperties.put(MysqlCrdConstants.FIELD_MYSQL_DB_ENCODING,
                new V1JSONSchemaPropsBuilder()
                        .withType(MysqlCrdConstants.TYPE_STRING)
                        .withEnum(MysqlCrdConstants.ALLOWED_ENCODINGS.stream().map(e -> (Object) e).toList())
                        .build());
        specProperties.put(MysqlCrdConstants.FIELD_CLUSTER_SIZE,
                new V1JSONSchemaPropsBuilder()
                        .withType(MysqlCrdConstants.TYPE_INTEGER)
                        .withDefault(MysqlCrdConstants.DEFAULT_CLUSTER_SIZE)
                        .withMinimum(MysqlCrdConstants.MIN_CLUSTER_SIZE)
                        .withMaximum(MysqlCrdConstants.MAX_CLUSTER_SIZE)
                        .build());
        specProperties.put(MysqlCrdConstants.FIELD_AUTOSCALING, buildAutoscalingSchema());
        specProperties.put(MysqlCrdConstants.FIELD_RESOURCE_LIMITS, buildResourceLimitsSchema());

        return new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_OBJECT)
                .withProperties(specProperties)
                .withRequired(List.of(MysqlCrdConstants.FIELD_AUTOSCALING))
                .build();
    }

    private V1JSONSchemaProps buildAutoscalingSchema() {
        V1JSONSchemaProps scaleRatioSchema = new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_NUMBER)
                .withMinimum(MysqlCrdConstants.MIN_SCALE_RATIO)
                .withMaximum(MysqlCrdConstants.MAX_SCALE_RATIO)
                .build();

        Map<String, V1JSONSchemaProps> autoscalingProperties = new LinkedHashMap<>();
        autoscalingProperties.put(MysqlCrdConstants.FIELD_AUTOSCALING_BY,
                new V1JSONSchemaPropsBuilder()
                        .withType(MysqlCrdConstants.TYPE_STRING)
                        .withEnum(MysqlCrdConstants.ALLOWED_AUTOSCALING_METRICS.stream().map(m -> (Object) m).toList())
                        .build());
        autoscalingProperties.put(MysqlCrdConstants.FIELD_SCALE_OUT, scaleRatioSchema);
        autoscalingProperties.put(MysqlCrdConstants.FIELD_SCALE_IN, scaleRatioSchema);

        return new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_OBJECT)
                .withProperties(autoscalingProperties)
                .withRequired(List.of(
                        MysqlCrdConstants.FIELD_AUTOSCALING_BY,
                        MysqlCrdConstants.FIELD_SCALE_IN,
                        MysqlCrdConstants.FIELD_SCALE_OUT))
                .build();
    }

    private V1JSONSchemaProps buildResourceLimitsSchema() {
        Map<String, V1JSONSchemaProps> limitProperties = new LinkedHashMap<>();
        limitProperties.put(MysqlCrdConstants.FIELD_CPU,
                new V1JSONSchemaPropsBuilder()
                        .withType(MysqlCrdConstants.TYPE_INTEGER)
                        .withMinimum(MysqlCrdConstants.MIN_CPU_CORES)
                        .build());
        limitProperties.put(MysqlCrdConstants.FIELD_RAM,
                new V1JSONSchemaPropsBuilder().withType(MysqlCrdConstants.TYPE_STRING).build());
        limitProperties.put(MysqlCrdConstants.FIELD_DISK,
                new V1JSONSchemaPropsBuilder().withType(MysqlCrdConstants.TYPE_STRING).build());

        return new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_OBJECT)
                .withProperties(limitProperties)
                .build();
    }

    private V1JSONSchemaProps buildStatusSchema() {
        Map<String, V1JSONSchemaProps> statusProperties = new LinkedHashMap<>();
        statusProperties.put(MysqlCrdConstants.FIELD_CLUSTER_SIZE,
                new V1JSONSchemaPropsBuilder().withType(MysqlCrdConstants.TYPE_INTEGER).build());
        statusProperties.put(MysqlCrdConstants.FIELD_PHASE,
                new V1JSONSchemaPropsBuilder().withType(MysqlCrdConstants.TYPE_STRING).build());

        return new V1JSONSchemaPropsBuilder()
                .withType(MysqlCrdConstants.TYPE_OBJECT)
                .withProperties(statusProperties)
                .build();
    }
}
