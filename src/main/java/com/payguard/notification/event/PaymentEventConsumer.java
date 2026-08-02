package com.payguard.notification.event;

import com.payguard.notification.service.NotificationService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentEventConsumer {

    private final NotificationService notificationService;

    public PaymentEventConsumer(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @KafkaListener(
            topics = {"payment.created", "payment.completed", "payment.failed"},
            groupId = "notification-service")
    public void onPaymentEvent(ConsumerRecord<String, String> record) {
        notificationService.handle(record.topic(), record.value());
    }
}
