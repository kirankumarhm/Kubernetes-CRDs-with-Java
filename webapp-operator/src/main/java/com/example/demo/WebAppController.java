package com.example.demo;

import io.fabric8.kubernetes.api.model.IntOrString;
import io.fabric8.kubernetes.api.model.OwnerReference;
import io.fabric8.kubernetes.api.model.OwnerReferenceBuilder;
import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.informers.ResourceEventHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Kubernetes controller that watches {@link WebApp} custom resources and reconciles
 * a matching {@link Deployment} and {@link Service} for each resource.
 */
public class WebAppController {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebAppController.class);

    private static final long RESYNC_PERIOD_MS = 30_000L;
    private static final int WEB_PORT = 80;
    private static final String APP_LABEL_KEY = "app";
    private static final String CONTAINER_NAME = "web";
    private static final String PHASE_APPLIED = "Applied";
    private static final String EVENT_ADD = "ADD";
    private static final String EVENT_UPDATE = "UPDATE";
    private static final String EVENT_DELETE = "DELETE";
    private static final String CHANGE_RESYNC_OR_METADATA = "resync/metadata";

    /**
     * Starts the informer loop watching {@link WebApp} resources across all namespaces.
     *
     * @param args command-line arguments (unused)
     * @throws InterruptedException if the main thread is interrupted while waiting
     */
    public static void main(String[] args) throws InterruptedException {
        try (KubernetesClient client = new KubernetesClientBuilder().build()) {
            client.resources(WebApp.class).inAnyNamespace().inform(
                    new ResourceEventHandler<WebApp>() {
                        @Override
                        public void onAdd(WebApp app) {
                            reconcile(client, app, EVENT_ADD);
                        }

                        @Override
                        public void onUpdate(WebApp oldApp, WebApp app) {
                            String reason = describeChange(oldApp, app);
                            reconcile(client, app, EVENT_UPDATE + " (" + reason + ")");
                        }

                        @Override
                        public void onDelete(WebApp app, boolean deletedFinalStateUnknown) {
                            String namespace = app.getMetadata().getNamespace();
                            String name = app.getMetadata().getName();
                            LOGGER.info("[{}] WebApp {}/{} deleted (finalStateUnknown={}, owned Deployment and Service will be garbage collected)",
                                    EVENT_DELETE, namespace, name, deletedFinalStateUnknown);
                        }
                    },
                    RESYNC_PERIOD_MS);

            LOGGER.info("Controller is watching...");
            Thread.currentThread().join();
        }
    }

    /**
     * Ensures the owned {@link Deployment}, {@link Service}, and status reflect the
     * desired state of the given {@link WebApp}.
     *
     * @param client    Kubernetes API client
     * @param app       custom resource to reconcile
     * @param eventType event label describing why reconciliation was triggered
     */
    static void reconcile(KubernetesClient client, WebApp app, String eventType) {
        String name = app.getMetadata().getName();
        String namespace = app.getMetadata().getNamespace();
        String image = app.getSpec().getImage();
        int replicas = app.getSpec().getReplicas();

        OwnerReference owner = new OwnerReferenceBuilder()
                .withApiVersion(app.getApiVersion())
                .withKind(app.getKind())
                .withName(name)
                .withUid(app.getMetadata().getUid())
                .withController(true)
                .build();

        Deployment deployment = new DeploymentBuilder()
                .withNewMetadata()
                    .withName(name)
                    .withNamespace(namespace)
                    .withOwnerReferences(owner)
                .endMetadata()
                .withNewSpec()
                    .withReplicas(replicas)
                    .withNewSelector()
                        .addToMatchLabels(APP_LABEL_KEY, name)
                    .endSelector()
                    .withNewTemplate()
                        .withNewMetadata()
                            .addToLabels(APP_LABEL_KEY, name)
                        .endMetadata()
                        .withNewSpec()
                            .addNewContainer()
                                .withName(CONTAINER_NAME)
                                .withImage(image)
                                .addNewPort()
                                    .withContainerPort(WEB_PORT)
                                .endPort()
                            .endContainer()
                        .endSpec()
                    .endTemplate()
                .endSpec()
                .build();

        Service service = new ServiceBuilder()
                .withNewMetadata()
                    .withName(name)
                    .withNamespace(namespace)
                    .withOwnerReferences(owner)
                .endMetadata()
                .withNewSpec()
                    .addToSelector(APP_LABEL_KEY, name)
                    .addNewPort()
                        .withPort(WEB_PORT)
                        .withTargetPort(new IntOrString(WEB_PORT))
                    .endPort()
                .endSpec()
                .build();

        // Create if missing, update if drifted
        client.resource(deployment).forceConflicts().serverSideApply();
        client.resource(service).forceConflicts().serverSideApply();

        boolean statusUpdated = false;
        if (app.getStatus() == null || !PHASE_APPLIED.equals(app.getStatus().getPhase())) {
            client.resources(WebApp.class).inNamespace(namespace).withName(name)
                    .editStatus(current -> {
                        WebAppStatus status = new WebAppStatus();
                        status.setPhase(PHASE_APPLIED);
                        current.setStatus(status);
                        return current;
                    });
            statusUpdated = true;
        }

        LOGGER.info("[{}] Handled WebApp {}/{} -> applied Deployment & Service (image={}, replicas={}, statusUpdated={})",
                eventType, namespace, name, image, replicas, statusUpdated);
    }

    /**
     * Summarizes what changed between two versions of a {@link WebApp} resource.
     *
     * @param oldApp previous resource state
     * @param newApp updated resource state
     * @return human-readable description of detected changes
     */
    private static String describeChange(WebApp oldApp, WebApp newApp) {
        List<String> changes = new ArrayList<>();

        WebAppSpec oldSpec = oldApp != null ? oldApp.getSpec() : null;
        WebAppSpec newSpec = newApp != null ? newApp.getSpec() : null;
        if (oldSpec != null && newSpec != null) {
            if (!Objects.equals(oldSpec.getImage(), newSpec.getImage())) {
                changes.add("image: " + oldSpec.getImage() + " -> " + newSpec.getImage());
            }
            if (oldSpec.getReplicas() != newSpec.getReplicas()) {
                changes.add("replicas: " + oldSpec.getReplicas() + " -> " + newSpec.getReplicas());
            }
        }

        String oldPhase = oldApp != null && oldApp.getStatus() != null ? oldApp.getStatus().getPhase() : null;
        String newPhase = newApp != null && newApp.getStatus() != null ? newApp.getStatus().getPhase() : null;
        if (!Objects.equals(oldPhase, newPhase)) {
            changes.add("status.phase: " + oldPhase + " -> " + newPhase);
        }

        return changes.isEmpty() ? CHANGE_RESYNC_OR_METADATA : String.join(", ", changes);
    }
}
