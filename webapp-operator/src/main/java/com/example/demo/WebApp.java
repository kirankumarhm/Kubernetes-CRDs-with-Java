package com.example.demo;

import io.fabric8.kubernetes.api.model.Namespaced;
import io.fabric8.kubernetes.client.CustomResource;
import io.fabric8.kubernetes.model.annotation.Group;
import io.fabric8.kubernetes.model.annotation.ShortNames;
import io.fabric8.kubernetes.model.annotation.Version;

/**
 * Custom resource definition representing a containerized web application
 * backed by a managed Deployment and Service.
 */
@Group("demo.example.com")
@Version("v1")
@ShortNames("wa")
public class WebApp extends CustomResource<WebAppSpec, WebAppStatus>
        implements Namespaced {
}
