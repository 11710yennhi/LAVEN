package iuh.fit.laven.service;

import java.time.LocalDateTime;

/** In-memory event; uses the existing chat message schema and adds no database columns. */
public record RefundChatNotification(String customerId, String orderId, boolean cancelled, LocalDateTime confirmedAt) {}
