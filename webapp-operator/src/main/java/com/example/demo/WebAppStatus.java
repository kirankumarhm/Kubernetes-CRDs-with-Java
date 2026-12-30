package com.example.demo;

/**
 * Observed status reported by {@link WebAppController} for a {@link WebApp} custom resource.
 */
public class WebAppStatus {

    private String phase;

    /**
     * Returns the current reconciliation phase.
     *
     * @return reconciliation phase string
     */
    public String getPhase() {
        return phase;
    }

    /**
     * Sets the current reconciliation phase.
     *
     * @param phase reconciliation phase string
     */
    public void setPhase(String phase) {
        this.phase = phase;
    }
}
