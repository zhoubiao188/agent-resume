package io.agentresume.core;

import java.util.Optional;

public interface LeaseManager {

    Optional<RunLease> tryAcquire(String runId, String owner);

    boolean isHeld(String runId);

    String holder(String runId);
}
