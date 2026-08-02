package com.payguard.notification.event;

import com.payguard.notification.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class ReconciliationConsumer {

    private final NotificationService notificationService;

    public ReconciliationConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(
            topics = "reconciliation.completed",
            groupId = "notification-service")
    public void onReconciliationCompleted(ConsumerRecord<String, String> record) {
        notificationService.handle(record.topic(), record.value());
    }
}
