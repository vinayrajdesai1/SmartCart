package com.smartcart.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Live order updates over Server-Sent Events (SSE).
 *
 * The browser opens one long-lived GET request (EventSource). When an order
 * changes, the server pushes a small JSON message down that connection, so
 * the customer's tracking page updates without polling. If the connection
 * drops, EventSource reconnects by itself.
 *
 * Messages are sent only AFTER the database transaction commits.
 */
@Service
public class LiveUpdateService {

    private static final Logger log = LoggerFactory.getLogger(LiveUpdateService.class);
    private static final long TIMEOUT_MS = 30 * 60 * 1000L;
    private static final int MAX_STREAMS_PER_USER = 5;

    private final Map<Integer, List<SseEmitter>> customers = new ConcurrentHashMap<>();
    private final Set<SseEmitter> admins = ConcurrentHashMap.newKeySet();

    public SseEmitter subscribeCustomer(int userId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        List<SseEmitter> list = customers.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        // Many open tabs for one user: close the oldest stream instead of growing forever.
        while (list.size() >= MAX_STREAMS_PER_USER) {
            SseEmitter oldest = list.remove(0);
            oldest.complete();
        }
        list.add(emitter);
        // The (possibly empty) list stays in the map: removing it here could
        // race with another tab of the same user subscribing at that moment.
        Runnable remove = () -> list.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        sendOrDrop(emitter, "connected", Map.of("ok", true), remove);
        return emitter;
    }

    public SseEmitter subscribeAdmin() {
        SseEmitter emitter = new SseEmitter(TIMEOUT_MS);
        admins.add(emitter);
        Runnable remove = () -> admins.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        sendOrDrop(emitter, "connected", Map.of("ok", true), remove);
        return emitter;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onStatusChanged(OrderEvents.OrderStatusChanged e) {
        Map<String, Object> payload = Map.of("orderId", e.orderId(), "status", e.status(), "label", e.label());
        toCustomer(e.userId(), "order-status", payload);
        toAdmins("order-status", payload);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPlaced(OrderEvents.OrderPlaced e) {
        Map<String, Object> payload = Map.of("orderId", e.orderId(),
                "customer", e.customerName() == null ? "" : e.customerName(), "total", e.total());
        toCustomer(e.userId(), "order-placed", payload);
        toAdmins("order-placed", payload);
    }

    /** Keeps idle connections open through proxies and finds dead ones. */
    @Scheduled(fixedRate = 25_000)
    public void heartbeat() {
        customers.forEach((userId, list) -> list.forEach(em -> ping(em, () -> list.remove(em))));
        admins.forEach(em -> ping(em, () -> admins.remove(em)));
    }

    public int openConnections() {
        return admins.size() + customers.values().stream().mapToInt(List::size).sum();
    }

    private void toCustomer(int userId, String event, Object data) {
        List<SseEmitter> list = customers.get(userId);
        if (list == null) return;
        for (SseEmitter em : list) sendOrDrop(em, event, data, () -> list.remove(em));
    }

    private void toAdmins(String event, Object data) {
        for (SseEmitter em : admins) sendOrDrop(em, event, data, () -> admins.remove(em));
    }

    private static void sendOrDrop(SseEmitter em, String event, Object data, Runnable remove) {
        try {
            em.send(SseEmitter.event().name(event).data(data));
        } catch (IOException | IllegalStateException e) {
            remove.run();
            log.debug("Dropped closed live-update stream: {}", e.getMessage());
        }
    }

    private static void ping(SseEmitter em, Runnable remove) {
        try {
            em.send(SseEmitter.event().comment("ping"));
        } catch (IOException | IllegalStateException e) {
            remove.run();
        }
    }
}
