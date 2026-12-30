# ✏️ Kubernetes CRDs with Java, for complete beginners

> Versions used: Fabric8 Kubernetes Client **8.0.0**, Java **17+**, Maven.

---

## 1. What is a CRD? 🤔

Kubernetes is like a government office that only accepts forms it knows: **Pod**, **Service**, **Deployment**.

What if you want to hand in a new form called **WebApp**? First you give the office a **blank form design**. That design is the **CRD** (Custom Resource Definition).

| Word | Plain meaning | Java idea |
|---|---|---|
| CRD | The blank form design | a `class` |
| Custom Resource (CR) | One filled-in form | an `object` |
| Controller | The clerk who reads forms and does the work | a program that keeps running |

![What is a CRD](crd-guide-with-image-folder/images/1-what-is-crd.png)

📌 **Remember:** a CRD only lets Kubernetes **store** your new thing. Nothing **happens** until a controller acts on it.

![Parts of a custom resource](crd-guide-with-image-folder/images/4-anatomy.png)

---

## 1b. Our real use case 🛒

Your team runs many small websites. For each one, someone must write a **Deployment** (keep copies running) and a **Service** (give them an address). That is about 30 lines of YAML, copied again and again, with mistakes.

With our CRD, a teammate writes only this:

```yaml
kind: WebApp
spec:
  image: nginx:1.27-alpine
  replicas: 2
```

Your controller writes the rest.

![Use case](crd-guide-with-image-folder/images/5-use-case.png)

---

## 2. The plan 🗺️

You write Java classes. A Maven plugin turns them into the CRD YAML, so you don't write it by hand.

![Java to cluster](crd-guide-with-image-folder/images/2-java-to-cluster.png)

---

## 2b. What kind of project is this? 🏗️

**A plain (normal) Java Maven project.** It is **not** Spring Boot and **not** Quarkus. It is just a program with a `main` method.

| Type | What it is | Used here? |
|---|---|---|
| Plain Maven | Java + a list of libraries in `pom.xml` | ✅ Yes |
| Spring Boot | A framework, mostly for web apps and services | ❌ No |
| Quarkus | Another framework, with its own operator extension | ❌ No |

So do **not** use start.spring.io or code.quarkus.io.

---

## 3. What to install 🧰

- **JDK 17 or newer** and **Maven**
- **Docker**, to run a practice cluster
- **kind** (a small Kubernetes on your laptop) and **kubectl**

```bash
kind create cluster --name crd-demo
kubectl get nodes        # wait until it says Ready
```

---

## 4. Create the project 📁

```bash
mkdir -p webapp-operator/src/main/java/com/example/demo
cd webapp-operator
```

Windows PowerShell: `mkdir webapp-operator\src\main\java\com\example\demo` then `cd webapp-operator`.

```text
webapp-operator/
├── pom.xml
├── shop.yaml
├── Dockerfile          (section 11)
├── operator.yaml       (section 11)
└── src/main/java/com/example/demo/
    ├── WebApp.java
    ├── WebAppSpec.java
    ├── WebAppStatus.java
    └── WebAppController.java
```

In IntelliJ, open `pom.xml` as a project, and reload Maven after every change to it.

### `pom.xml`

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0">
  <modelVersion>4.0.0</modelVersion>
  <groupId>com.example</groupId>
  <artifactId>webapp-operator</artifactId>
  <version>1.0.0</version>

  <properties>
    <maven.compiler.release>17</maven.compiler.release>
    <project.build.sourceEncoding>UTF-8</project.build.sourceEncoding>
    <fabric8.version>8.0.0</fabric8.version>
  </properties>

  <dependencies>
    <dependency>
      <groupId>io.fabric8</groupId>
      <artifactId>kubernetes-client</artifactId>
      <version>${fabric8.version}</version>
    </dependency>
    <dependency>
      <groupId>io.fabric8</groupId>
      <artifactId>generator-annotations</artifactId>
      <version>${fabric8.version}</version>
    </dependency>
    <dependency>
      <groupId>org.slf4j</groupId>
      <artifactId>slf4j-simple</artifactId>
      <version>2.0.17</version>
    </dependency>
  </dependencies>

  <build>
    <plugins>
      <!-- makes the CRD YAML from your classes -->
      <plugin>
        <groupId>io.fabric8</groupId>
        <artifactId>crd-generator-maven-plugin</artifactId>
        <version>${fabric8.version}</version>
        <executions>
          <execution><goals><goal>generate</goal></goals></execution>
        </executions>
      </plugin>
      <!-- makes one runnable jar, needed for Docker -->
      <plugin>
        <groupId>org.apache.maven.plugins</groupId>
        <artifactId>maven-shade-plugin</artifactId>
        <version>3.6.0</version>
        <executions>
          <execution>
            <phase>package</phase>
            <goals><goal>shade</goal></goals>
            <configuration>
              <transformers>
                <transformer implementation="org.apache.maven.plugins.shade.resource.ServicesResourceTransformer"/>
                <transformer implementation="org.apache.maven.plugins.shade.resource.ManifestResourceTransformer">
                  <mainClass>com.example.demo.WebAppController</mainClass>
                </transformer>
              </transformers>
            </configuration>
          </execution>
        </executions>
      </plugin>
    </plugins>
  </build>
</project>
```

---

## 5. The Java classes ☕

### `WebAppSpec.java`: what you **want**

```java
package com.example.demo;

import io.fabric8.generator.annotation.Max;
import io.fabric8.generator.annotation.Min;
import io.fabric8.generator.annotation.Required;

public class WebAppSpec {
    @Required
    private String image;

    @Min(1)
    @Max(5)
    private int replicas = 1;

    public String getImage() { return image; }
    public void setImage(String image) { this.image = image; }
    public int getReplicas() { return replicas; }
    public void setReplicas(int replicas) { this.replicas = replicas; }
}
```

### `WebAppStatus.java`: what the controller **did**

```java
package com.example.demo;

public class WebAppStatus {
    private String phase;

    public String getPhase() { return phase; }
    public void setPhase(String phase) { this.phase = phase; }
}
```

### `WebApp.java`

```java
package com.example.demo;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.ShortNames;
import io.fabric8.kubernetes.model.annotation.Version;

@Group("demo.example.com")
@Version("v1")
@ShortNames("wa")
public class WebApp extends CustomResource<WebAppSpec, WebAppStatus>
        implements Namespaced {
}
```

---

## 6. Build and install the CRD 🚀

```bash
mvn clean package
kubectl apply -f target/classes/META-INF/fabric8/webapps.demo.example.com-v1.yml
kubectl get crd
```

✅ **You should see** `webapps.demo.example.com` in the list.

---

## 7. Ask for a website 🌐

### `shop.yaml`

```yaml
apiVersion: demo.example.com/v1
kind: WebApp
metadata:
  name: shop
spec:
  image: nginx:1.27-alpine
  replicas: 2
```

```bash
kubectl apply -f shop.yaml
kubectl get wa        # shop is saved
kubectl get pods      # nothing yet! no controller is running
```

---

## 8. The controller 👷

![Controller loop](crd-guide-with-image-folder/images/3-controller-loop.png)

### What is the job of the controller?

In short: **watch what you asked for (`WebApp`), compare it with what actually exists in the cluster, and fix any difference.** This is called the **reconcile loop**.

| Step | What the controller does |
|---|---|
| 1. **Watch** | Listens for `ADD`, `UPDATE`, and `DELETE` events on `WebApp` objects in every namespace — and re-checks every 30 seconds in case something drifted. |
| 2. **Build** | Turns your 2 settings (`image` and `replicas`) into the full `Deployment` and `Service` objects, linked back to the `WebApp` via an `OwnerReference`. |
| 3. **Apply** | Sends both to Kubernetes with `serverSideApply()` — creates them if missing, updates them if anything changed (including self-repairing a deleted `Service`). |
| 4. **Report** | Writes `status.phase: Applied` back to the `WebApp` so you know it was handled, and logs the event and what changed. |
| 5. **Clean up** | On delete, Kubernetes automatically removes the owned `Deployment`, `Service`, and `Pods` because of the `OwnerReference`. |

> **Why every 30 seconds?** Even if nobody edits `shop.yaml`, someone might delete `svc/shop` directly. The resync catches that drift and recreates it automatically.

### Controller sequence diagram

```mermaid
sequenceDiagram
    actor User
    participant API as Kubernetes API Server
    participant Informer as Fabric8 Informer
    participant Ctrl as WebAppController
    participant K8s as Deployment and Service

    User->>API: kubectl apply -f shop.yaml
    API-->>API: Validate against CRD schema (image required, replicas 1-5)
    alt Invalid spec (for example, replicas: 10)
        API-->>User: Reject (Invalid value)
    else Valid WebApp
        API->>Informer: Watch event ADD default/shop
        Informer->>Ctrl: onAdd(app)
        Ctrl->>Ctrl: Build OwnerReference, Deployment, Service
        Ctrl->>K8s: serverSideApply(Deployment)
        Ctrl->>K8s: serverSideApply(Service)
        Ctrl->>API: editStatus(phase = Applied)
        Ctrl-->>Ctrl: Log [ADD] Handled WebApp default/shop

        Note over Informer,Ctrl: On spec change or every 30s resync
        Informer->>Ctrl: onUpdate(oldApp, newApp)
        Ctrl->>Ctrl: describeChange(oldApp, newApp)
        Ctrl->>K8s: serverSideApply(Deployment and Service)
        Ctrl-->>Ctrl: Log [UPDATE (reason)] Handled WebApp default/shop

        User->>API: kubectl delete wa shop
        API->>Informer: Watch event DELETE default/shop
        Informer->>Ctrl: onDelete(app, finalStateUnknown)
        Ctrl-->>Ctrl: Log [DELETE] WebApp default/shop deleted
        API->>K8s: Garbage-collect owned Deployment, Service, and Pods
    end
```

### `WebAppController.java`

```java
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
```

---

## 9. Run it: what you achieve ✨

**Terminal 1** (leave it running):

```bash
mvn compile exec:java -Dexec.mainClass=com.example.demo.WebAppController
```

✅ Expected lines include `Controller is watching...` and `[ADD] Handled WebApp default/shop -> applied Deployment & Service (image=nginx:1.27-alpine, replicas=2, statusUpdated=true)`.

**Terminal 2.** Outputs below are examples; your random names and ages will differ.

### Test 1: a website appeared from 2 settings

```bash
kubectl get deploy,svc,pods
```

```text
deployment.apps/shop        2/2   ...
service/shop                ClusterIP ... 80/TCP
pod/shop-xxxxx-aaaaa        1/1   Running
pod/shop-xxxxx-bbbbb        1/1   Running
```

You never wrote a Deployment or a Service.

### Test 2: open the website

```bash
kubectl port-forward svc/shop 8080:80
```

Open `http://localhost:8080`. ✅ You see **Welcome to nginx!** Press Ctrl+C to stop.

### Test 3: it repairs itself

```bash
kubectl delete service shop
kubectl get svc       # wait up to 30 seconds: shop is back
```

### Test 4: change the order

In `shop.yaml`, set `image: httpd:2.4-alpine` and `replicas: 3`, then:

```bash
kubectl apply -f shop.yaml
kubectl get pods      # 3 new pods appear
```

Port-forward again. ✅ The page now says **It works!**

### 🏆 What you achieved

You taught Kubernetes a new word, **WebApp**, and wrote a robot that turns it into a running website and keeps it that way.

To remove it all: `kubectl delete wa shop` (the Deployment, Service and Pods go too). Run `kubectl apply -f shop.yaml` again before section 11.

---

## 10. If something goes wrong 🔧

| You see | Try this |
|---|---|
| `no matches for kind "WebApp"` | Apply the CRD (section 6) |
| Red imports | Reload Maven |
| Pods show `ImagePullBackOff` | Check the image name and your internet |
| `403 Forbidden` in operator logs | Apply `operator.yaml` again and check its permissions |

---

## 11. Next step: run the controller inside Kubernetes 🏠

Now it stops when you close your laptop terminal. Let's make it live in the cluster. **Stop Terminal 1 first** (Ctrl+C).

### `Dockerfile`

```dockerfile
FROM eclipse-temurin:17-jre
COPY target/webapp-operator-1.0.0.jar /app.jar
USER 1000
ENTRYPOINT ["java", "-jar", "/app.jar"]
```

### `operator.yaml`

The controller needs an identity and permission (this is called **RBAC**).

```yaml
apiVersion: v1
kind: ServiceAccount
metadata:
  name: webapp-operator
  namespace: default
---
apiVersion: rbac.authorization.k8s.io/v1
kind: ClusterRole
metadata:
  name: webapp-operator
rules:
  - apiGroups: ["demo.example.com"]
    resources: ["webapps"]
    verbs: ["get", "list", "watch"]
  - apiGroups: ["demo.example.com"]
    resources: ["webapps/status"]
    verbs: ["get", "patch", "update"]
  - apiGroups: ["apps"]
    resources: ["deployments"]
    verbs: ["get", "list", "watch", "create", "patch", "update"]
  - apiGroups: [""]
    resources: ["services"]
    verbs: ["get", "list", "watch", "create", "patch", "update"]
---
apiVersion: rbac.authorization.k8s.io/v1
kind: ClusterRoleBinding
metadata:
  name: webapp-operator
subjects:
  - kind: ServiceAccount
    name: webapp-operator
    namespace: default
roleRef:
  apiGroup: rbac.authorization.k8s.io
  kind: ClusterRole
  name: webapp-operator
---
apiVersion: apps/v1
kind: Deployment
metadata:
  name: webapp-operator
  namespace: default
spec:
  replicas: 1
  selector:
    matchLabels:
      app: webapp-operator
  template:
    metadata:
      labels:
        app: webapp-operator
    spec:
      serviceAccountName: webapp-operator
      containers:
        - name: operator
          image: webapp-operator:1.0
          imagePullPolicy: IfNotPresent
```

### Build and deploy

```bash
mvn clean package
docker build -t webapp-operator:1.0 .
kind load docker-image webapp-operator:1.0 --name crd-demo
kubectl apply -f operator.yaml
kubectl logs -f deployment/webapp-operator
```

✅ The log shows `Controller is watching...`. Repeat Test 3: it works with nothing running in your terminal.

### After this
Add the number of ready Pods to `status`, then try the **Java Operator SDK** for retries and bigger controllers.
