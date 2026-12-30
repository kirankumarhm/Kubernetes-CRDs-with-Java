# ✏️ Kubernetes MySQL CRD Operator in Java (Official K8s Java Client)

> Versions used: **Spring Boot 3.5.8**, **Official Kubernetes Java Client (`io.kubernetes:client-java`) 28.0.0**, **Java 17+**, **Maven**, **`apiextensions.k8s.io/v1`**, **Actuator + Prometheus**, **Docker (multi-stage, non-root)**.
>
> Inspired by Hin Lam's series:
> [Part 1 — Kubernetes Custom Resource Definition](https://blog.hinlam.com/kubernetes-custom-resource-definition-implement-in-java-part-1-a9e726e78c98) &
> [Part 2 — Coding K8S Resource in Java](https://blog.hinlam.com/coding-k8s-resource-in-java-part-2-java-client-4d3341687477),
> modernized to current APIs and **real `StatefulSet` + `Service` + `Secret` reconciliation**.

---

## 1. What is a CRD? 🤔

| Word | Plain meaning | Java idea |
|---|---|---|
| CRD (`mysqls.database.hinlam.io`) | The blank form design + validation rules | a `class` |
| Custom Resource (`first-mysql.yaml`) | One filled-in `MySQL` order | an `object` |
| Operator (`mysql-crd-operator`) | Watches `MySQL` objects and creates/scales the real database resources | a long-running service |

---

## 2. What resources does the operator create for each `MySQL` CR? 🏗️

When you run `kubectl apply -f first-mysql.yaml` (`name: mysql-cluster-a`), the operator creates **4 owned resources** (all linked via `OwnerReference`, so `kubectl delete ms mysql-cluster-a` removes them automatically):

| Resource | Name | Why it exists |
|---|---|---|
| **`Secret`** | `mysql-cluster-a-auth` | Stores a randomly generated `root-password` (created once, never overwritten on scale). |
| **Headless `Service`** | `mysql-cluster-a-headless` | `clusterIP: None`, port `3306` — gives each pod a stable DNS name (`mysql-cluster-a-0.mysql-cluster-a-headless.default.svc.cluster.local`). |
| **Client `Service`** | `mysql-cluster-a` | Stable port `3306` endpoint. Configurable type: `ClusterIP` (default), `NodePort`, or `LoadBalancer`. |
| **`StatefulSet`** | `mysql-cluster-a` | Runs `mysql:<mysql-version>` pods (`replicas = spec.cluster-size`), mounts persistent storage (`PVC` per pod at `/var/lib/mysql`), sets `MYSQL_ROOT_PASSWORD` from the `Secret`, applies `CPU`/`RAM`/`Disk` limits, and configures TCP `3306` readiness/liveness probes. |

> **Why `StatefulSet` instead of `Deployment`?**
> Databases need **stable pod identities** (`mysql-cluster-a-0`, `mysql-cluster-a-1`, ...), **ordered startup**, and **dedicated persistent storage (`PVC`) per pod**. A plain `Deployment` shares/replaces random pod names and is meant for stateless apps like `webapp-operator`.

### What happens when you increase replicas (`cluster-size`)?

When you run:
```bash
kubectl scale ms mysql-cluster-a --replicas=3
# or edit spec.cluster-size in first-mysql.yaml and re-apply
```

1. **Kubernetes API server validates** `cluster-size` against the CRD schema (`1..7`). Values like `9` are rejected immediately.
2. **Operator receives a `MODIFIED` event** on `mysql-cluster-a`.
3. **`MysqlWorkloadReconcilerServiceImpl` patches `StatefulSet/mysql-cluster-a`** with `spec.replicas: 3` (leaving immutable `volumeClaimTemplates` untouched).
4. **Kubernetes creates `pod/mysql-cluster-a-2`** with its own new `PVC` (`data-mysql-cluster-a-2`) and stable DNS name (`mysql-cluster-a-2.mysql-cluster-a-headless.default.svc.cluster.local:3306`).
5. **The operator updates `status.cluster-size: 3` and `status.phase: Reconciled`.**
6. **Client `Service` (`mysql-cluster-a:3306`)** automatically updates its Endpoints to include the ready pod(s).

> ⚠️ **Important database caveat (read this!):**
> Scaling a `StatefulSet` from `2` → `3` adds a **new independent MySQL pod** with its own empty disk — it does **not** automatically configure MySQL primary/replica data replication or failover!
> For real replicated production MySQL clusters, use **MySQL Group Replication / InnoDB Cluster**, **Percona Operator for MySQL**, **MySQL Operator for Kubernetes**, or **Vitess**.

---

## 3. How this compares to `webapp-operator` ⚖️

| Feature | `webapp-operator` | `mysql-crd-java` |
|---|---|---|
| Framework | Plain Java Maven | Spring Boot `3.5.8` + Actuator + Prometheus |
| K8s Client | Fabric8 (`8.0.0`) | Official K8s Java Client (`28.0.0`) |
| CRD Authoring | Annotations + Maven plugin | Programmatic `V1CustomResourceDefinitionBuilder` |
| Managed Workload | `Deployment` + `Service` (stateless nginx/httpd) | `StatefulSet` + headless `Service` + client `Service` + `Secret` + per-pod `PVC` |
| Observability & Resilience | Informer resync + SLF4J | Background watch + exponential backoff, graceful shutdown, MDC logs, `HealthIndicator`, Prometheus metrics |

---

## 4. Sequence diagram

```mermaid
sequenceDiagram
    actor User
    participant API as Kubernetes API Server
    participant Ctrl as MysqlControllerServiceImpl
    participant Rec as MysqlWorkloadReconcilerServiceImpl
    participant K8s as Secret, Services, StatefulSet & Pods

    User->>API: kubectl apply -f generated/mysql-crd.yaml
    User->>API: kubectl apply -f k8s/operator.yaml
    API->>Ctrl: Start operator pod (UID 10001, RBAC)
    Ctrl->>API: Open Watch stream on database.hinlam.io/v1alpha1 mysqls

    User->>API: kubectl apply -f first-mysql.yaml
    API-->>API: Validate OpenAPI v3 schema (cluster-size 1..7, encoding enum)
    alt Invalid spec (for example, cluster-size: 9)
        API-->>User: Reject (Invalid value)
    else Valid MySQL CR
        API->>Ctrl: Watch event ADDED default/mysql-cluster-a
        Ctrl->>Rec: reconcile(client, resource)
        Rec->>K8s: Create Secret (mysql-cluster-a-auth) if missing
        Rec->>K8s: Create headless Service (mysql-cluster-a-headless)
        Rec->>K8s: Create client Service (mysql-cluster-a:3306)
        Rec->>K8s: Create/Patch StatefulSet (replicas=2, mysql:8.0, PVC)
        Ctrl->>API: PATCH mysqls/status (cluster-size=2, phase=Reconciled)

        User->>API: kubectl scale ms mysql-cluster-a --replicas=3
        API->>Ctrl: Watch event MODIFIED default/mysql-cluster-a
        Ctrl->>Rec: reconcile -> patch StatefulSet replicas=3
        K8s-->>K8s: Spawn mysql-cluster-a-2 + PVC
        Ctrl->>API: PATCH mysqls/status (cluster-size=3, phase=Reconciled)

        User->>API: kubectl delete ms mysql-cluster-a
        API->>Ctrl: Watch event DELETED default/mysql-cluster-a
        API->>K8s: Garbage-collect Secret, Services & StatefulSet (OwnerReference)
    end
```

---

## 5. Project structure 📁

```text
mysql-crd-java/
├── pom.xml
├── Dockerfile                                  (multi-stage, non-root UID 10001)
├── .dockerignore
├── first-mysql.yaml                            (sample MySQL CR)
├── k8s/
│   └── operator.yaml                           (ServiceAccount, RBAC, Service, Deployment)
├── generated/
│   ├── mysql-crd.yaml
│   └── mysql-crd.json
└── src/
    ├── main/
    │   ├── java/com/example/mysqlcrd/
    │   │   ├── MysqlCrdApplication.java
    │   │   ├── config/
    │   │   │   ├── MysqlCrdProperties.java
    │   │   │   └── MysqlWatchHealthIndicator.java
    │   │   ├── model/
    │   │   │   └── MysqlCrdConstants.java
    │   │   ├── runner/
    │   │   │   └── MysqlCrdRunner.java
    │   │   └── service/
    │   │       ├── MysqlCrdBuilderService.java
    │   │       ├── MysqlCrdExportService.java
    │   │       ├── MysqlControllerService.java
    │   │       ├── MysqlWorkloadReconcilerService.java
    │   │       └── impl/
    │   │           ├── MysqlCrdBuilderServiceImpl.java
    │   │           ├── MysqlCrdExportServiceImpl.java
    │   │           ├── MysqlControllerServiceImpl.java
    │   │           └── MysqlWorkloadReconcilerServiceImpl.java
    │   └── resources/
    │       └── application.yml
    └── test/
        └── java/com/example/mysqlcrd/service/impl/
            ├── MysqlCrdBuilderServiceImplTest.java
            └── MysqlControllerServiceImplTest.java
```

---

## 6. Build, deploy, and run 🚀

### Option A: Run operator inside Kubernetes with Docker (recommended)

```bash
cd mysql-crd-java

# 1. Build & run unit tests
mvn clean package

# 2. Build multi-stage non-root Docker image
docker build -t mysql-crd-operator:1.0.0 .

# 3. Load into kind (for cloud clusters: docker tag + docker push to your registry)
kind load docker-image mysql-crd-operator:1.0.0 --name crd-demo

# 4. Install CRD & operator
kubectl apply -f generated/mysql-crd.yaml
kubectl apply -f k8s/operator.yaml
kubectl rollout status deployment/mysql-crd-operator
kubectl logs -f deployment/mysql-crd-operator
```

### Option B: Run operator locally against your cluster

```bash
cd mysql-crd-java
mvn clean package
java -jar target/mysql-crd-java-1.0.0.jar          # regenerates generated/mysql-crd.yaml & .json
kubectl apply -f generated/mysql-crd.yaml
java -jar target/mysql-crd-java-1.0.0.jar \
  --mysql-crd.controller.enabled=true \
  --mysql-crd.controller.namespace=default
```

### Create, verify, and scale a MySQL cluster

```bash
# Apply sample MySQL CR (uses laptop-friendly cluster-size: 2, RAM: 1Gi, Disk: 1Gi)
kubectl apply -f first-mysql.yaml

# Check everything the operator created
kubectl get ms,statefulset,svc,pods,pvc,secret
kubectl get hinlamdb

# Scale up to 3 pods
kubectl scale ms mysql-cluster-a --replicas=3
kubectl get pods -w

# Delete everything (OwnerReference garbage-collects Secret, Services & StatefulSet)
# Note: Kubernetes retains StatefulSet PVCs by default so you don't lose data accidentally!
kubectl delete ms mysql-cluster-a
kubectl delete pvc -l app.kubernetes.io/instance=mysql-cluster-a   # manual data cleanup
```

---

## 7. How to access MySQL (inside AND outside Kubernetes) 🔌

### Step 1: Get the generated root password

```bash
MYSQL_PASSWORD=$(kubectl get secret mysql-cluster-a-auth -o jsonpath='{.data.root-password}' | base64 -d)
echo "$MYSQL_PASSWORD"
```

### Inside Kubernetes (from another Pod / microservice)

| Target | Hostname | Port |
|---|---|---|
| Client Service (any ready pod) | `mysql-cluster-a.default.svc.cluster.local` | `3306` |
| Specific Pod 0 | `mysql-cluster-a-0.mysql-cluster-a-headless.default.svc.cluster.local` | `3306` |
| Specific Pod 1 | `mysql-cluster-a-1.mysql-cluster-a-headless.default.svc.cluster.local` | `3306` |

### Quick shell inside a MySQL pod

```bash
kubectl exec -it mysql-cluster-a-0 -- mysql -u root -p
```

### Outside Kubernetes — Option 1: `kubectl port-forward` (best for dev & `kind`)

```bash
kubectl port-forward svc/mysql-cluster-a 3306:3306
```

Then in another terminal (or DBeaver / MySQL Workbench / IntelliJ Database tool):
- **Host:** `127.0.0.1`
- **Port:** `3306`
- **User:** `root`
- **Password:** value from `mysql-cluster-a-auth` Secret

```bash
mysql -h 127.0.0.1 -P 3306 -u root -p
```

### Outside Kubernetes — Option 2: `NodePort`

Set `MYSQL_CRD_SERVICE_TYPE: "NodePort"` in `k8s/operator.yaml` (or pass `--mysql-crd.workload.service-type=NodePort`), re-apply, delete & let the operator recreate the client `Service`, then check the assigned port:

```bash
kubectl get svc mysql-cluster-a
# Connect to <NODE_IP>:<NODE_PORT> (port in range 30000-32767)
```

*(For `kind`, expose extra port mappings in the `kind` cluster config if you want `localhost:<NODE_PORT>`.)*

### Outside Kubernetes — Option 3: `LoadBalancer` (cloud EKS / GKE / AKS / MetalLB)

Set `MYSQL_CRD_SERVICE_TYPE: "LoadBalancer"` in `k8s/operator.yaml`. Your cloud provider assigns a public/private external IP or DNS name:

```bash
kubectl get svc mysql-cluster-a -w
# Connect to <EXTERNAL-IP>:3306
```

*(On `minikube`, run `minikube tunnel` in a separate terminal to allocate an external IP. For security, restrict `loadBalancerSourceRanges` or use a private VPC load balancer — never expose port `3306` openly to the internet!)*

> **Why not a regular Ingress?**
> Standard Kubernetes `Ingress` only routes **HTTP/HTTPS** (L7). MySQL speaks raw **TCP port `3306`** (L4). To expose TCP via a gateway, use either `LoadBalancer`, `NodePort`, VPN/bastion, or Gateway API `TCPRoute` / NGINX Ingress TCP Services ConfigMap.

---

## 8. Observability, health & security 🔒

- **Operator endpoints** (`kubectl port-forward svc/mysql-crd-operator 8080:8080`):
  - Liveness: `GET http://localhost:8080/actuator/health/liveness`
  - Readiness (includes `mysqlWatcher`): `GET http://localhost:8080/actuator/health/readiness`
  - Prometheus metrics: `GET http://localhost:8080/actuator/prometheus`
    - `mysql_crd_events_total{type="ADD|UPDATE|DELETED|ERROR"}`
    - `mysql_crd_watch_reconnects_total`
    - `mysql_crd_status_updates_total`
- **Least-privilege RBAC** in [k8s/operator.yaml](k8s/operator.yaml):
  - `database.hinlam.io/mysqls`: `get`, `list`, `watch`
  - `database.hinlam.io/mysqls/status`: `get`, `patch`, `update`
  - `apps/statefulsets`: `get`, `list`, `watch`, `create`, `patch`, `update`
  - `core/services`: `get`, `list`, `watch`, `create`, `patch`, `update`
  - `core/secrets`: `get`, `create`
- **Container hardening**: non-root `UID 10001`, `readOnlyRootFilesystem: true`, `allowPrivilegeEscalation: false`, `capabilities.drop: ["ALL"]`, `seccompProfile: RuntimeDefault`, CPU/memory requests & limits, graceful shutdown (`@PreDestroy`).

---

## 9. Production readiness checklist ✅

Before running a real production MySQL operator:
1. **Replication & HA data layer**: Add MySQL Group Replication / InnoDB Cluster (or adopt Percona MySQL Operator / MySQL Operator / Vitess).
2. **Operator HA**: Run `replicas: 2+` with `Lease`-based leader election (`LeaderElectingController` from `client-java-extended`).
3. **Informer + WorkQueue + Finalizers**: Move from raw `Watch` to `SharedInformerFactory` + `ControllerBuilder` with rate-limited retries and finalizers for backup/cleanup tasks.
4. **TLS, Backups & PodDisruptionBudget**: Enable MySQL TLS certs (cert-manager), automated backups (CronJob/S3), and `PodDisruptionBudget` (`minAvailable: 1`).
5. **Security & CI/CD**: Add `NetworkPolicy`, Helm/Kustomize overlays, Trivy/Cosign image scanning & signing, and pin container images by SHA256 digest.
6. **External Secrets**: Integrate Vault / External Secrets Operator instead of self-generated Kubernetes Secrets when required by compliance.

---

## 10. Configuration reference ⚙️

| Property | Env variable | Default |
|---|---|---|
| `server.port` | `SERVER_PORT` | `8080` |
| `mysql-crd.group` | `MYSQL_CRD_GROUP` | `database.hinlam.io` |
| `mysql-crd.version` | `MYSQL_CRD_VERSION` | `v1alpha1` |
| `mysql-crd.kind` | `MYSQL_CRD_KIND` | `MySQL` |
| `mysql-crd.short-name` | `MYSQL_CRD_SHORT_NAME` | `ms` |
| `mysql-crd.export-enabled` | `MYSQL_CRD_EXPORT_ENABLED` | `true` (`false` in Docker) |
| `mysql-crd.controller.enabled` | `MYSQL_CRD_CONTROLLER_ENABLED` | `false` (`true` in Docker) |
| `mysql-crd.controller.namespace` | `MYSQL_CRD_NAMESPACE` | `default` |
| `mysql-crd.controller.update-status` | `MYSQL_CRD_UPDATE_STATUS` | `true` |
| `mysql-crd.controller.initial-backoff-ms` | `MYSQL_CRD_INITIAL_BACKOFF_MS` | `1000` |
| `mysql-crd.controller.max-backoff-ms` | `MYSQL_CRD_MAX_BACKOFF_MS` | `30000` |
| `mysql-crd.workload.enabled` | `MYSQL_CRD_WORKLOAD_ENABLED` | `true` |
| `mysql-crd.workload.service-type` | `MYSQL_CRD_SERVICE_TYPE` | `ClusterIP` |
| `mysql-crd.workload.default-storage-size` | `MYSQL_CRD_DEFAULT_STORAGE` | `1Gi` |
| `mysql-crd.workload.default-cpu-request` | `MYSQL_CRD_DEFAULT_CPU_REQUEST` | `100m` |
| `mysql-crd.workload.default-memory-request` | `MYSQL_CRD_DEFAULT_MEMORY_REQUEST` | `512Mi` |

---

## 11. Troubleshooting 🔧

| You see | Try this |
|---|---|
| `no matches for kind "MySQL"` | Run `kubectl apply -f generated/mysql-crd.yaml` first |
| `Invalid value: 9: should be less than or equal to 7` | CRD OpenAPI v3 validation working; use `cluster-size` `1..7` |
| `403 Forbidden` creating `statefulsets`/`services`/`secrets` | Re-apply `k8s/operator.yaml` so updated `ClusterRole` takes effect |
| Pod stuck `Pending` on `kind` | Lower `resource-limits.RAM` / `Disk` in `first-mysql.yaml` or check `kubectl describe pod mysql-cluster-a-0` |
| Connection refused on `localhost:3306` | Confirm pod is `1/1 Running` (`kubectl get pods`) and `kubectl port-forward svc/mysql-cluster-a 3306:3306` is still running |
| Access denied for `root` | Read the generated password from `mysql-cluster-a-auth` Secret (Step 1 of section 7) |
