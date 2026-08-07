package com.payguard.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final ProcessedEventRepository processedEvents;
    private final NotificationRepository notifications;
    private final ObjectMapper objectMapper;
    private final TemplateService templates;
    private final PreferenceService preferences;
    private final List<NotificationChannel> channels;

    public NotificationService(
            ProcessedEventRepository processedEvents,
            NotificationRepository notifications,
            ObjectMapper objectMapper,
            TemplateService templates,
            PreferenceService preferences,
            List<NotificationChannel> channels) {
        this.processedEvents = processedEvents;
        this.notifications = notifications;
        this.objectMapper = objectMapper;
        this.templates = templates;
        this.preferences = preferences;
        this.channels = channels;
    }

    @Transactional
    public void handle(String topic, String payload) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            String eventId = text(node, "event_id");
            if (eventId == null || processedEvents.existsById(eventId)) {
                return;
            }

            String merchantId = text(node, "merchant_id");
            PreferenceService.MerchantPreferences prefs = preferences.resolve(merchantId, topic);
            if (!prefs.enabled()) {
                recordSuppressed(merchantId, eventId, topic, "merchant preferences disabled");
                processedEvents.save(new ProcessedEvent(eventId));
                return;
            }

            String subject = buildSubject(topic, node);
            String body = templates.render(topic, node);
            NotificationChannel channel = resolveChannel(prefs.channels());
            Notification notification = new Notification(
                    UUID.randomUUID().toString(),
                    merchantId,
                    eventId,
                    topic,
                    channel.name(),
                    "merchant-" + merchantId + "@notifications.local",
                    subject,
                    NotificationStatus.PENDING);
            channel.deliver(notification, body);
            notification.markSent();
            notifications.save(notification);
            processedEvents.save(new ProcessedEvent(eventId));
            log.info("Notification delivered for merchant {} on topic {}", merchantId, topic);
        } catch (Exception ex) {
            throw new IllegalStateException("failed to process notification event on topic " + topic, ex);
        }
    }

    public List<Notification> listByMerchant(String merchantId, NotificationStatus status) {
        if (status == null) {
            return notifications.findByMerchantIdOrderByCreatedAtDesc(merchantId);
        }
        return notifications.findByMerchantIdAndStatusOrderByCreatedAtDesc(merchantId, status);
    }

    private void recordSuppressed(String merchantId, String eventId, String topic, String reason) {
        Notification notification = new Notification(
                UUID.randomUUID().toString(),
                merchantId,
                eventId,
                topic,
                "NONE",
                "suppressed",
                reason,
                NotificationStatus.SUPPRESSED);
        notifications.save(notification);
        log.info("Notification suppressed for merchant {} on topic {}: {}", merchantId, topic, reason);
    }

    private NotificationChannel resolveChannel(List<String> preferred) {
        for (String name : preferred) {
            for (NotificationChannel channel : channels) {
                if (channel.name().equalsIgnoreCase(name)) {
                    return channel;
                }
            }
        }
        return channels.get(0);
    }

    private String buildSubject(String topic, JsonNode node) {
        return switch (topic) {
            case "payment.created" -> "Payment created: " + text(node, "transaction_id");
            case "payment.completed" -> "Payment completed: " + text(node, "transaction_id");
            case "payment.failed" -> "Payment failed: " + text(node, "transaction_id");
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
