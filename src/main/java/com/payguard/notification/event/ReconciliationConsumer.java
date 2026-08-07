package com.payguard.notification.event;

import com.payguard.notification.kafka.AvroJsonConverter;
import com.payguard.notification.service.NotificationService;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class ReconciliationConsumer {

    private final NotificationService notificationService;
    private final AvroJsonConverter avroJsonConverter;

    public ReconciliationConsumer(NotificationService notificationService, AvroJsonConverter avroJsonConverter) {
        this.notificationService = notificationService;
        this.avroJsonConverter = avroJsonConverter;
    }

    @KafkaListener(
            topics = "reconciliation.completed",
            groupId = "notification-service",
            containerFactory = "avroKafkaListenerContainerFactory")
    public void onReconciliationCompleted(ConsumerRecord<String, SpecificRecord> record) throws Exception {
        notificationService.handle(record.topic(), avroJsonConverter.toJson(record.value()));
    }
}
