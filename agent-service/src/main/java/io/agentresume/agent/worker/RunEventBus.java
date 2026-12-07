package io.agentresume.agent.worker;

import io.agentresume.core.JournalStore;
import io.agentresume.core.RunEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Persist first, publish second. A subscriber replays the journal from its
 * last seen sequence and then receives live frames without gaps or duplicates.
 */
@Component
public class RunEventBus {

    private static final Logger log = LoggerFactory.getLogger(RunEventBus.class);

    private final JournalStore store;
    private final Map<String, Channel> channels = new ConcurrentHashMap<>();

    public RunEventBus(JournalStore store) {
        this.store = store;
    }

    public RunEvent append(String runId, long fencingToken, String type, String stepId,
                           String message, Map<String, Object> data) {
        RunEvent event = store.appendEvent(runId, fencingToken, type, stepId, message, data);
        Channel channel = channels.get(runId);
        if (channel != null) {
            synchronized (channel.monitor) {
                for (Subscriber subscriber : List.copyOf(channel.subscribers)) {
                    if (event.seq() <= subscriber.lastDelivered) {
                        continue;
                    }
                    try {
                        subscriber.listener.accept(event);
                        subscriber.lastDelivered = event.seq();
                    } catch (RuntimeException e) {
                        log.debug("subscriber failed for run {}, removing it", runId, e);
                        channel.subscribers.remove(subscriber);
                    }
                }
            }
        }
        return event;
    }

    public Subscription subscribe(String runId, long afterSeq, Consumer<RunEvent> listener) {
        Channel channel = channels.computeIfAbsent(runId, ignored -> new Channel());
        Subscriber subscriber = new Subscriber(afterSeq, listener);
        synchronized (channel.monitor) {
            // Reading inside the monitor closes the race with append(): an
            // event is either in the backlog or delivered live, never both.
            long last = afterSeq;
            for (RunEvent event : store.eventsAfter(runId, afterSeq)) {
                if (event.seq() > last) {
                    listener.accept(event);
                    last = event.seq();
                }
            }
            subscriber.lastDelivered = last;
            channel.subscribers.add(subscriber);
        }
        return () -> {
            synchronized (channel.monitor) {
                channel.subscribers.remove(subscriber);
            }
        };
    }

    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private static final class Channel {
        private final Object monitor = new Object();
        private final List<Subscriber> subscribers = new ArrayList<>();
    }

    private static final class Subscriber {
        private long lastDelivered;
        private final Consumer<RunEvent> listener;

        private Subscriber(long lastDelivered, Consumer<RunEvent> listener) {
            this.lastDelivered = lastDelivered;
            this.listener = listener;
        }
    }
}
