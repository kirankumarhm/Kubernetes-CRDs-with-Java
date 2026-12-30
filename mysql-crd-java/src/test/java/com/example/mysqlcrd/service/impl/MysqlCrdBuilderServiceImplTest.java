package com.example.mysqlcrd.service.impl;

import com.example.mysqlcrd.config.MysqlCrdProperties;
import com.example.mysqlcrd.model.MysqlCrdConstants;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinition;
import io.kubernetes.client.openapi.models.V1CustomResourceDefinitionVersion;
import io.kubernetes.client.openapi.models.V1JSONSchemaProps;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MysqlCrdBuilderServiceImplTest {

    @Test
    @DisplayName("Should build valid MySQL apiextensions/v1 CRD with schema, printer columns, and subresources")
    void shouldBuildMySqlCrd_withExpectedMetadataAndSchema() {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        MysqlCrdBuilderServiceImpl service = new MysqlCrdBuilderServiceImpl(properties);

        V1CustomResourceDefinition crd = service.buildCrd();

        assertThat(crd.getApiVersion()).isEqualTo(MysqlCrdConstants.CRD_API_VERSION);
        assertThat(crd.getKind()).isEqualTo(MysqlCrdConstants.CRD_KIND);
        assertThat(crd.getMetadata().getName()).isEqualTo("mysqls.database.hinlam.io");
        assertThat(crd.getSpec().getGroup()).isEqualTo("database.hinlam.io");
        assertThat(crd.getSpec().getScope()).isEqualTo(MysqlCrdConstants.SCOPE_NAMESPACED);
        assertThat(crd.getSpec().getNames().getShortNames()).containsExactly("ms");
        assertThat(crd.getSpec().getNames().getCategories()).containsExactly("hinlamdb", "all");

        V1CustomResourceDefinitionVersion version = crd.getSpec().getVersions().get(0);
        assertThat(version.getName()).isEqualTo("v1alpha1");
        assertThat(version.getServed()).isTrue();
        assertThat(version.getStorage()).isTrue();
        assertThat(version.getAdditionalPrinterColumns()).hasSize(1);
        assertThat(version.getAdditionalPrinterColumns().get(0).getName()).isEqualTo("ClusterSize");
        assertThat(version.getSubresources().getScale().getSpecReplicasPath()).isEqualTo(".spec.cluster-size");
        assertThat(version.getSubresources().getScale().getStatusReplicasPath()).isEqualTo(".status.cluster-size");

        Map<String, V1JSONSchemaProps> rootProps = version.getSchema().getOpenAPIV3Schema().getProperties();
        assertThat(rootProps).containsKeys("spec", "status");

        Map<String, V1JSONSchemaProps> specProps = rootProps.get("spec").getProperties();
        assertThat(specProps).containsKeys("mysql-version", "mysql-db-encoding", "cluster-size", "autoscaling", "resource-limits");
        assertThat(specProps.get("cluster-size").getMaximum()).isEqualTo(7.0);
        assertThat(specProps.get("cluster-size").getMinimum()).isEqualTo(1.0);
        assertThat(rootProps.get("spec").getRequired()).containsExactly("autoscaling");
    }

    @Test
    @DisplayName("Should export valid YAML and JSON manifests without Gson OffsetDateTime errors")
    void shouldExportCrdToYamlAndJson() throws Exception {
        MysqlCrdProperties properties = new MysqlCrdProperties();
        properties.setOutputDir("target/test-generated");

        MysqlCrdBuilderServiceImpl builderService = new MysqlCrdBuilderServiceImpl(properties);
        MysqlCrdExportServiceImpl exportService = new MysqlCrdExportServiceImpl(properties);

        List<Path> files = exportService.export(builderService.buildCrd());

        assertThat(files).hasSize(2);
        String yaml = Files.readString(files.get(0));
        assertThat(yaml)
                .contains("apiVersion: apiextensions.k8s.io/v1")
                .contains("kind: CustomResourceDefinition")
                .contains("name: mysqls.database.hinlam.io")
                .contains("default: 3")
                .contains("served: true");
    }
}
