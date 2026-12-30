package com.example.mysqlcrd.service;

import java.time.Instant;

/**
 * Manages the Kubernetes watch/reconcile loop for MySQL custom resources.
 */
public interface MysqlControllerService {

    /**
     * Starts watching MySQL custom resources in the configured namespace on a
     * managed background thread with automatic reconnection and backoff.
     */
    void startWatching();

    /**
     * Gracefully stops the background watch loop.
     */
    void stopWatching();

    /**
     * Reports whether the controller is actively connected and watching.
     *
     * @return {@code true} if the watch loop is healthy and active
     */
    boolean isWatching();

    /**
     * Returns the timestamp of the most recently handled watch event, if any.
     *
     * @return instant of last processed event, or {@code null}
     */
    Instant getLastEventTimestamp();

    /**
     * Returns the most recent watch error message, if any.
     *
     * @return last error summary, or {@code null} when healthy
     */
    String getLastError();
}
