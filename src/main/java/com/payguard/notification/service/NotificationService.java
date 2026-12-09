package com.payguard.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payguard.notification.channel.NoOpChannel;
import com.payguard.notification.channel.NotificationChannel;
import com.payguard.notification.domain.Notification;
import com.payguard.notification.domain.NotificationStatus;
import com.payguard.notification.domain.ProcessedEvent;
import com.payguard.notification.repository.NotificationRepository;
import com.payguard.notification.repository.ProcessedEventRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRepository notifications;
    private final ObjectMapper objectMapper;
    private final TemplateService templates;
    private final PreferenceService preferences;
    private final List<NotificationChannel> channels;
    private final TransactionTemplate transactionTemplate;

    public NotificationService(
            ProcessedEventRepository processedEvents,
            NotificationRepository notifications,
            ObjectMapper objectMapper,
            TemplateService templates,
            PreferenceService preferences,
            List<NotificationChannel> channels,
            PlatformTransactionManager transactionManager) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.objectMapper = objectMapper;
        this.templates = templates;
        this.preferences = preferences;
        this.channels = channels;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /**
     * Delivers one notification for an inbound event, at most once.
     *
     * <p>The SMTP send used to sit inside the {@code @Transactional} method alongside the
     * {@code ProcessedEvent} insert. If the send succeeded and the commit then failed — a connection
     * blip, a rollback triggered further up, the DLQ replaying the record — the dedupe marker was
     * never written, so the next delivery sent the merchant a second copy of an email that had
     * already gone out. A sent email cannot be rolled back, so it has to be the last thing that
     * happens.
     *
     * <p>The ordering is therefore: claim the event id in its own committed transaction, then
     * deliver, then record the result. Claiming first means a crash mid-delivery drops the
     * notification rather than duplicating it — the correct trade for an email, and the reason the
     * PENDING row is persisted before the send so an operator can see what was in flight.
     */
    public void handle(String topic, String payload) {
        JsonNode node;
        String eventId;
        try {
            node = objectMapper.readTree(payload);
            eventId = text(node, "event_id");
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse notification event on topic " + topic, ex);
        }

        if (eventId == null) {
            log.warn("Discarding event on topic {} with no event_id", topic);
            return;
        }
        if (!claim(eventId)) {
            log.debug("Skipping already-processed event {} on topic {}", eventId, topic);
            return;
        }

        String merchantId = text(node, "merchant_id");
        PreferenceService.MerchantPreferences prefs = preferences.resolve(merchantId, topic);
        if (!prefs.enabled()) {
            recordSuppressed(merchantId, eventId, topic, "merchant preferences disabled");
            return;
        }

        String subject = buildSubject(topic, node);
        String body = templates.render(topic, node);
        NotificationChannel channel = resolveChannel(prefs.channels());

        Notification notification = transactionTemplate.execute(status -> notifications.save(new Notification(
                UUID.randomUUID().toString(),
                merchantId,
                eventId,
                topic,
                channel.name(),
                "merchant-" + merchantId + "@notifications.local",
                subject,
                NotificationStatus.PENDING)));

        try {
            channel.deliver(notification, body);
        } catch (RuntimeException ex) {
            // The PENDING row stays, flipped to FAILED, so a failed delivery is visible in
            // GET /v1/notifications rather than existing only as a log line.
            updateStatus(notification.getId(), false);
            log.error("Delivery failed for merchant {} on topic {}", merchantId, topic, ex);
            throw ex;
        }

        updateStatus(notification.getId(), true);
        log.info("Notification delivered for merchant {} on topic {}", merchantId, topic);
    }

    private void updateStatus(UUID id, boolean sent) {
        transactionTemplate.executeWithoutResult(status -> notifications.findById(id).ifPresent(notification -> {
            if (sent) {
                notification.markSent();
            } else {
                notification.markFailed();
            }
        }));
    }

    /**
     * Reserves an event id, returning false when another consumer thread or replica already has it.
     *
     * <p>Runs in its own committed transaction so the claim survives a later delivery failure. The
     * unique primary key is the arbiter — an {@code exists} check alone races with a concurrent
     * partition assignment or a DLQ replay running alongside the live consumer.
     */
    private boolean claim(String eventId) {
        try {
            return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
                if (processedEvents.existsById(eventId)) {
                    return false;
                }
                processedEvents.saveAndFlush(new ProcessedEvent(eventId));
                return true;
            }));
        } catch (DataIntegrityViolationException ex) {
            return false;
        }
    }

    @Transactional(readOnly = true)
    public List<Notification> listByMerchant(String merchantId, NotificationStatus status) {
        if (status == null) {
            return notifications.findByMerchantIdOrderByCreatedAtDesc(merchantId);
        }
        return notifications.findByMerchantIdAndStatusOrderByCreatedAtDesc(merchantId, status);
    }

    private void recordSuppressed(String merchantId, String eventId, String topic, String reason) {
        transactionTemplate.executeWithoutResult(status -> notifications.save(new Notification(
                UUID.randomUUID().toString(),
                merchantId,
                eventId,
                topic,
                "NONE",
                "suppressed",
                reason,
                NotificationStatus.SUPPRESSED)));
        log.info("Notification suppressed for merchant {} on topic {}: {}", merchantId, topic, reason);
    }

    /**
     * Picks the first requested channel that is actually registered.
     *
     * <p>The fallback is deliberately the no-op LOG channel and not {@code channels.get(0)}. That
     * index resolved to whichever bean the classpath scan happened to order first — in this service,
     * the email channel. So an unrecognised or empty channel list, including the {@code List.of("LOG")}
     * that {@link PreferenceService} degrades to when it cannot confirm consent, quietly escalated to
     * sending the merchant an email. The fallback for "we do not know where this should go" must be
     * the channel that contacts nobody.
     */
    private NotificationChannel resolveChannel(List<String> preferred) {
        for (String name : preferred) {
            for (NotificationChannel channel : channels) {
                if (channel.name().equalsIgnoreCase(name)) {
                    return channel;
                }
            }
        }
        log.warn("No registered channel among {}; falling back to {}", preferred, NoOpChannel.NAME);
        return channels.stream()
                .filter(channel -> NoOpChannel.NAME.equalsIgnoreCase(channel.name()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "no " + NoOpChannel.NAME + " channel registered; refusing to guess a delivery channel"));
    }

    private String buildSubject(String topic, JsonNode node) {
        return switch (topic) {
            case "payment.created" -> "Payment created: " + text(node, "transaction_id");
            case "payment.completed" -> "Payment completed: " + text(node, "transaction_id");
            case "payment.failed" -> "Payment failed: " + text(node, "transaction_id");
            case "payment.held" -> "Payment held for review: " + text(node, "transaction_id");
            case "payment.refunded" -> "Payment refunded: " + text(node, "transaction_id");
            case "fraud.alert.high" -> "High-severity fraud alert: " + text(node, "transaction_id");
            case "fraud.alert.medium" -> "Fraud review alert: " + text(node, "transaction_id");
            case "reconciliation.completed" -> "Settlement report ready: " + text(node, "settlement_id");
            default -> "PayGuard event on " + topic;
        };
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
