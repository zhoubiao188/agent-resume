package io.agentresume.agent.domain;

/**
 * The three configurations used by the fault-injection experiment.
 *
 * <ul>
 *   <li>NAIVE: no journal, a retry starts over with a fresh idempotency key.</li>
 *   <li>JOURNAL_ONLY: intents/results are journaled, but the retry uses a fresh
 *       key. The agent comes back to the right step and still refunds twice.</li>
 *   <li>DURABLE: journal + deterministic key. The downstream deduplicates the
 *       retry.</li>
 * </ul>
 */
public enum DurabilityMode {
    NAIVE,
    JOURNAL_ONLY,
    DURABLE;

    public static DurabilityMode from(String value) {
        if (value == null || value.isBlank()) {
            return DURABLE;
        }
        try {
            return valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return DURABLE;
        }
    }
}
