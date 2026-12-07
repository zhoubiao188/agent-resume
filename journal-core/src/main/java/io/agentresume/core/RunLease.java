package io.agentresume.core;

/**
 * An exclusive right to drive a run. The fencing token increases every time a
 * lease is acquired, so a paused old worker cannot keep writing after a new one
 * takes over.
 */
public interface RunLease extends AutoCloseable {

    String runId();

    String owner();

    long fencingToken();

    boolean isValid();

    @Override
    void close();
}
