package io.agentresume.core;

/**
 * Thrown when a worker that lost its lease tries to write. Fencing turns a
 * split-brain into a failed write instead of a duplicated side effect.
 */
public class StaleLeaseException extends JournalException {

    public StaleLeaseException(String runId, long supplied, long current) {
        super("stale fencing token for run " + runId + ": supplied=" + supplied + ", current=" + current);
    }
}
