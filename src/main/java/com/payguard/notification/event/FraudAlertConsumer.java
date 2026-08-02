package com.payguard.notification.event;

import com.payguard.notification.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class FraudAlertConsumer {

    private final NotificationService notificationService;

    public FraudAlertConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(
            topics = {"fraud.alert.high", "fraud.alert.medium"},
            groupId = "notification-service")
    public void onFraudAlert(ConsumerRecord<String, String> record) {
        notificationService.handle(record.topic(), record.value());
    }
}
