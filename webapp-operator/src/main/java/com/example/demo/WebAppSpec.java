package com.example.demo;

import io.fabric8.generator.annotation.Max;
import io.fabric8.generator.annotation.Min;
import io.fabric8.generator.annotation.Required;

/**
 * Desired state specification for a {@link WebApp} custom resource.
 */
public class WebAppSpec {

    @Required
    private String image;

    @Min(1)
    @Max(5)
    private int replicas = 1;

    /**
     * Returns the container image to deploy.
     *
     * @return container image reference
     */
    public String getImage() {
        return image;
    }

    /**
     * Sets the container image to deploy.
     *
     * @param image container image reference
     */
    public void setImage(String image) {
        this.image = image;
    }

    /**
     * Returns the desired number of replicas.
     *
     * @return replica count between 1 and 5
     */
    public int getReplicas() {
        return replicas;
    }

    /**
     * Sets the desired number of replicas.
     *
     * @param replicas replica count between 1 and 5
     */
    public void setReplicas(int replicas) {
        this.replicas = replicas;
    }
}
