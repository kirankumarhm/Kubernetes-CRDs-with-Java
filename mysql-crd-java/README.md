# ✏️ Kubernetes MySQL CRD Operator in Java (Official K8s Java Client)

> Versions used: **Spring Boot 3.5.8**, **Official Kubernetes Java Client (`io.kubernetes:client-java`) 28.0.0**, **Java 17+**, **Maven**, **`apiextensions.k8s.io/v1`**, **Actuator + Prometheus**, **Docker (multi-stage, non-root)**.
>
> Inspired by Hin Lam's series:
> [Part 1 — Kubernetes Custom Resource Definition](https://blog.hinlam.com/kubernetes-custom-resource-definition-implement-in-java-part-1-a9e726e78c98) &
> [Part 2 — Coding K8S Resource in Java](https://blog.hinlam.com/coding-k8s-resource-in-java-part-2-java-client-4d3341687477),
> modernized from 2019 (`apiextensions/v1beta1`, Spring Boot 2.1, Java 11) to current stable APIs and production-grade operator structure.

---

## 1. What is a CRD? 🤔

Kubernetes comes with built-in resource kinds like **Pod**, **Service**, and **Deployment**.
If you want Kubernetes to store and validate a new resource called **`MySQL`**, you first register a **CRD (Custom Resource Definition)**.

| Word | Plain meaning | Java idea |
|---|---|---|
| CRD (`mysqls.database.hinlam.io`) | The blank form design + validation rules | a `class` |
| Custom Resource (`first-mysql.yaml`) | One filled-in `MySQL` order | an `object` |
| Controller (`MysqlControllerServiceImpl`) | The resilient background service that watches `MySQL` objects, updates `.status`, and exports metrics/health | a long-running service |

📌 **Remember:** applying the CRD only lets Kubernetes **store and validate** `MySQL` resources. Nothing reacts to them until the controller runs.

---

## 2. How this compares to `webapp-operator` ⚖️

| Feature | `webapp-operator` | `mysql-crd-java` |
|---|---|---|
| Framework | Plain Java Maven | Spring Boot `3.5.8` + Actuator + Prometheus |
| K8s Client | Fabric8 (`io.fabric8:kubernetes-client` `8.0.0`) | Official K8s Java Client (`io.kubernetes:client-java` `28.0.0`) |
| CRD Authoring | Java annotations (`@Min`, `@Max`, `@Required`) + Maven plugin | Programmatic `V1CustomResourceDefinitionBuilder` |
| Resilience & Observability | Informer resync + SLF4J | Background watch loop, exponential backoff, graceful shutdown, MDC correlation IDs, `HealthIndicator`, Prometheus metrics |
| Deployment | Single-stage `Dockerfile` + `operator.yaml` | Multi-stage non-root `Dockerfile`, `.dockerignore`, hardened `k8s/operator.yaml` (probes, `readOnlyRootFilesystem`, `seccompProfile`, resource limits) |

---

## 3. Project structure 📁

```text
mysql-crd-java/
├── pom.xml
├── Dockerfile                                  (multi-stage, non-root UID 10001)
├── .dockerignore
├── first-mysql.yaml                            (sample MySQL CR)
├── k8s/
│   └── operator.yaml                           (ServiceAccount, RBAC, Service, hardened Deployment)
├── generated/                                  (created when export-enabled=true)
│   ├── mysql-crd.yaml
│   └── mysql-crd.json
└── src/
    ├── main/
    │   ├── java/com/example/mysqlcrd/
    │   │   ├── MysqlCrdApplication.java
    │   │   ├── config/
    │   │   │   ├── MysqlCrdProperties.java     (type-safe @ConfigurationProperties)
    │   │   │   └── MysqlWatchHealthIndicator.java (Actuator readiness probe)
    │   │   ├── model/
    │   │   │   └── MysqlCrdConstants.java      (schema fields, enums, bounds)
    │   │   ├── runner/
    │   │   │   └── MysqlCrdRunner.java
    │   │   └── service/
    │   │       ├── MysqlCrdBuilderService.java
    │   │       ├── MysqlCrdExportService.java
    │   │       ├── MysqlControllerService.java
    │   │       └── impl/
    │   │           ├── MysqlCrdBuilderServiceImpl.java
    │   │           ├── MysqlCrdExportServiceImpl.java
    │   │           └── MysqlControllerServiceImpl.java
    │   └── resources/
    │       └── application.yml
    └── test/
        └── java/com/example/mysqlcrd/service/impl/
            ├── MysqlCrdBuilderServiceImplTest.java
            └── MysqlControllerServiceImplTest.java
```

---

## 4. What is the job of the controller? 👷

In short: **stay connected to Kubernetes, watch every `MySQL` resource, reconcile its `.status` to match `.spec`, expose health/metrics, and survive disconnects or restarts.**

| Step | What it does |
|---|---|
| 1. **Build** | `MysqlCrdBuilderServiceImpl` constructs `mysqls.database.hinlam.io` (`apiextensions.k8s.io/v1`) with OpenAPI v3 validation, `ClusterSize` printer column, `ms` short name, `hinlamdb` category, and `status`/`scale` subresources. |
| 2. **Export** | When `mysql-crd.export-enabled=true`, `MysqlCrdExportServiceImpl` writes clean `generated/mysql-crd.yaml` and `generated/mysql-crd.json` using `JSON.getGson()` (fixes Java 17/21 `OffsetDateTime` reflection), prunes empty builder collections while preserving `subresources.status: {}`, and normalizes `3.0` → `3`. |
| 3. **Watch (Resilient)** | `MysqlControllerServiceImpl` runs on a dedicated background thread (`mysql-crd-watcher`), automatically reconnects when the 5-minute watch times out or errors with exponential backoff (`1s` → `30s`), and shuts down cleanly on `SIGTERM`. |
| 4. **Reconcile Status** | Patches `status.cluster-size` and `status.phase=Reconciled` using JSON Merge Patch on `mysqls/status` only when drift exists (prevents self-triggering update loops). |
| 5. **Observe** | Attaches MDC fields (`correlationId`, `mysqlResource`, `eventType`) to every log line, exposes `/actuator/health/liveness`, `/actuator/health/readiness` (backed by `MysqlWatchHealthIndicator`), and Prometheus metrics at `/actuator/prometheus`. |

### Sequence diagram

```mermaid
sequenceDiagram
    actor User
    participant API as Kubernetes API Server
    participant Ctrl as MysqlControllerServiceImpl
    participant Obs as Actuator & Prometheus

    User->>API: kubectl apply -f generated/mysql-crd.yaml
    API-->>User: CRD mysqls.database.hinlam.io installed

    User->>API: kubectl apply -f k8s/operator.yaml
    API->>Ctrl: Start pod (non-root UID 10001, ServiceAccount RBAC)
    Ctrl->>API: Open Watch stream on database.hinlam.io/v1alpha1 mysqls
    API-->>Ctrl: Stream established
    Ctrl->>Obs: Readiness UP (watching=true)

    User->>API: kubectl apply -f first-mysql.yaml
    API-->>API: Validate OpenAPI v3 schema
    alt Invalid spec (cluster-size: 9 or bad encoding)
        API-->>User: Reject (Invalid value)
    else Valid MySQL CR
        API->>Ctrl: Watch event ADDED default/mysql-cluster-a
        Ctrl->>API: PATCH mysqls/status (cluster-size=5, phase=Reconciled)
        Ctrl->>Obs: Increment mysql.crd.events.total{type="ADD"}
        Ctrl-->>Ctrl: Log [ADD] with correlationId, mysqlResource, spec

        User->>API: kubectl scale ms mysql-cluster-a --replicas=6
        API->>Ctrl: Watch event MODIFIED default/mysql-cluster-a
        Ctrl->>API: PATCH mysqls/status (cluster-size=6, phase=Reconciled)
        Ctrl->>Obs: Increment mysql.crd.events.total{type="UPDATE"}

        User->>API: kubectl delete ms mysql-cluster-a
        API->>Ctrl: Watch event DELETED default/mysql-cluster-a
        Ctrl->>Obs: Increment mysql.crd.events.total{type="DELETED"}
    end

    Note over Ctrl,API: On watch timeout/error -> reconnect with exponential backoff (1s..30s)
```

---

## 5. Run locally (dev mode) 💻

```bash
cd mysql-crd-java

# 1. Build and run unit tests
mvn clean package

# 2. Generate CRD manifests (generated/mysql-crd.yaml & .json)
java -jar target/mysql-crd-java-1.0.0.jar

# 3. Install CRD on your cluster
kubectl apply -f generated/mysql-crd.yaml
kubectl get crd mysqls.database.hinlam.io

# 4. Run the controller locally (leave running in Terminal 1)
java -jar target/mysql-crd-java-1.0.0.jar \
  --mysql-crd.controller.enabled=true \
  --mysql-crd.controller.namespace=default
```

In **Terminal 2**:

```bash
kubectl apply -f first-mysql.yaml
kubectl get ms                          # shows ClusterSize column
kubectl get hinlamdb                    # category lookup
kubectl scale ms mysql-cluster-a --replicas=6
curl -s http://localhost:8080/actuator/health/readiness
curl -s http://localhost:8080/actuator/prometheus | grep mysql_crd
kubectl delete ms mysql-cluster-a
```

---

## 6. Build with Docker & deploy to Kubernetes (in-cluster) 🐳

### Step 1: Build the hardened multi-stage image

[Dockerfile](Dockerfile) compiles with `eclipse-temurin:17-jdk-alpine` and runs as non-root `appuser` (`UID 10001`) on `eclipse-temurin:17-jre-alpine` with container-aware JVM flags (`-XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0 -XX:+ExitOnOutOfMemoryError`).

```bash
cd mysql-crd-java
docker build -t mysql-crd-operator:1.0.0 .
```

### Step 2: Load into `kind` (or push to your registry)

For **local `kind`**:
```bash
kind load docker-image mysql-crd-operator:1.0.0 --name crd-demo
```

For **production registry (EKS / GKE / AKS / Docker Hub / GHCR)**:
```bash
docker tag mysql-crd-operator:1.0.0 ghcr.io/<org>/mysql-crd-operator:1.0.0
docker push ghcr.io/<org>/mysql-crd-operator:1.0.0
# Update spec.template.spec.containers[0].image in k8s/operator.yaml
# and pin by digest (@sha256:...) in production!
```

### Step 3: Deploy CRD and operator

```bash
kubectl apply -f generated/mysql-crd.yaml
kubectl apply -f k8s/operator.yaml

# Verify rollout, readiness, and logs
kubectl rollout status deployment/mysql-crd-operator
kubectl logs -f deployment/mysql-crd-operator
```

### Step 4: Verify probes and metrics inside the cluster

```bash
kubectl port-forward svc/mysql-crd-operator 8080:8080
curl -s http://localhost:8080/actuator/health/readiness
curl -s http://localhost:8080/actuator/prometheus | grep mysql_crd
```

---

## 7. Security & observability built into `k8s/operator.yaml` 🔒

- **Least-privilege RBAC**: `ClusterRole` grants only `get`, `list`, `watch` on `mysqls` and `get`, `patch`, `update` on `mysqls/status`.
- **Non-root container**: `runAsNonRoot: true`, `runAsUser: 10001`, `allowPrivilegeEscalation: false`, `capabilities.drop: ["ALL"]`, `seccompProfile: RuntimeDefault`.
- **Immutable filesystem**: `readOnlyRootFilesystem: true` with an `emptyDir` mounted at `/tmp`.
- **Graceful shutdown**: `server.shutdown: graceful` + `terminationGracePeriodSeconds: 30` + `@PreDestroy` closes the active watch cleanly on `SIGTERM`.
- **Health probes**:
  - `livenessProbe` → `/actuator/health/liveness`
  - `readinessProbe` → `/actuator/health/readiness` (includes `mysqlWatcher` — marks Pod unready when watch drops!)
- **Custom Prometheus metrics**:
  - `mysql_crd_events_total{type="ADD|UPDATE|DELETED|ERROR"}`
  - `mysql_crd_watch_reconnects_total`
  - `mysql_crd_status_updates_total`

---

## 8. Production readiness guide (going from demo → real enterprise prod) ✅

This project gives you the production **skeleton** (observability, backoff, status reconciliation, hardened Docker & K8s manifests). Before running a real database operator in production, implement these remaining items:

1. **Real workload reconciliation**
   - Currently the controller reconciles `MySQL` `.status` (`cluster-size`, `phase`). In production, reconcile a `StatefulSet`, headless `Service`, `ConfigMap`, `Secret`, `PersistentVolumeClaim`, and `PodDisruptionBudget` — or delegate to **Java Operator SDK** (`io.javaoperatorsdk:operator-framework`) / **Percona MySQL Operator** / **Vitess**.
2. **High availability & leader election**
   - `k8s/operator.yaml` runs `replicas: 1` (`strategy: Recreate`) so two pods don't double-reconcile.
   - To run `replicas: 2+`, enable `coordination.k8s.io/v1` **Lease**-based leader election (`LeaderElectingController` from `client-java-extended`).
3. **Informer cache + work queue + finalizers**
   - Replace the raw `Watch` loop with `SharedInformerFactory` + `ControllerBuilder` (tracks `resourceVersion`, resyncs from cache, retries failed reconciles with rate limiting).
   - Add Kubernetes **finalizers** if deleting a `MySQL` CR requires cleanup outside Kubernetes (backups, DNS, cloud volumes).
4. **Admission webhooks & multi-version CRDs**
   - Add validating/mutating admission webhooks for cross-field rules that OpenAPI v3 cannot express (for example, `scale-in < scale-out`).
5. **Supply chain & CI/CD**
   - Use **Helm** or **Kustomize** overlays (`dev`, `staging`, `prod`).
   - Run **Trivy/Grype** vulnerability scans, sign images with **Cosign**, generate **SBOMs**, and pin base images + deployment images by SHA256 digest.
   - Add a Kubernetes **`NetworkPolicy`** restricting ingress on port `8080` to Prometheus and egress only to the K8s API server.
   - Configure Prometheus alerts on `mysql_crd_watch_reconnects_total` spikes or `mysqlWatcher` readiness `DOWN`.
6. **Secrets management**
   - Never put database passwords in CR `.spec`. Reference Kubernetes `Secret` names provisioned via External Secrets Operator / Vault.

---

## 9. Configuration reference ⚙️

| Property | Env variable | Default |
|---|---|---|
| `server.port` | `SERVER_PORT` | `8080` |
| `mysql-crd.group` | `MYSQL_CRD_GROUP` | `database.hinlam.io` |
| `mysql-crd.version` | `MYSQL_CRD_VERSION` | `v1alpha1` |
| `mysql-crd.kind` | `MYSQL_CRD_KIND` | `MySQL` |
| `mysql-crd.short-name` | `MYSQL_CRD_SHORT_NAME` | `ms` |
| `mysql-crd.output-dir` | `MYSQL_CRD_OUTPUT_DIR` | `generated` |
| `mysql-crd.export-enabled` | `MYSQL_CRD_EXPORT_ENABLED` | `true` (`false` in Docker) |
| `mysql-crd.controller.enabled` | `MYSQL_CRD_CONTROLLER_ENABLED` | `false` (`true` in Docker) |
| `mysql-crd.controller.namespace` | `MYSQL_CRD_NAMESPACE` | `default` (Pod namespace in K8s) |
| `mysql-crd.controller.initial-backoff-ms` | `MYSQL_CRD_INITIAL_BACKOFF_MS` | `1000` |
| `mysql-crd.controller.max-backoff-ms` | `MYSQL_CRD_MAX_BACKOFF_MS` | `30000` |
| `mysql-crd.controller.update-status` | `MYSQL_CRD_UPDATE_STATUS` | `true` |

---

## 10. Troubleshooting 🔧

| You see | Try this |
|---|---|
| `no matches for kind "MySQL"` | Run `kubectl apply -f generated/mysql-crd.yaml` first |
| `Invalid value: 9: should be less than or equal to 7` | OpenAPI v3 validation is working; use `cluster-size` `1..7` |
| `readinessProbe` failing (`mysqlWatcher: DOWN`) | Check operator logs for `403 Forbidden` (RBAC), `404` (CRD missing), or API connectivity |
| `403 Forbidden` patching `mysqls/status` | Re-apply `k8s/operator.yaml` and confirm `ClusterRoleBinding` matches pod `namespace` |
| Watch disconnects after 5 minutes | Expected Kubernetes watch timeout — controller automatically reconnects with backoff |
