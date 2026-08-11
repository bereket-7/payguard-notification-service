package com.payguard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payguard.notification.channel.NoOpChannel;
import com.payguard.notification.domain.Notification;
import com.payguard.notification.domain.NotificationStatus;
import com.payguard.notification.domain.ProcessedEvent;
import com.payguard.notification.repository.NotificationRepository;
import com.payguard.notification.repository.ProcessedEventRepository;
import com.payguard.notification.service.PreferenceService.MerchantPreferences;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.ResourcelessTransactionManager;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    private static final String MERCHANT_ID = "550e8400-e29b-41d4-a716-446655440000";

    @Mock
    private ProcessedEventRepository processedEvents;

    @Mock
    private NotificationRepository notifications;

    @Mock
    private TemplateService templates;

    @Mock
    private PreferenceService preferences;

    private NotificationService service;

    @BeforeEach
    void setUp() {
        service = new NotificationService(
                processedEvents,
                notifications,
                new ObjectMapper(),
                templates,
                preferences,
                List.of(new NoOpChannel()),
                new ResourcelessTransactionManager());
    }

    @Test
    void skipsDuplicateEventIds() {
        when(processedEvents.existsById("evt_dup")).thenReturn(true);

        service.handle(
                "payment.created",
                """
                {"event_id":"evt_dup","merchant_id":"%s","transaction_id":"txn_1"}
                """.formatted(MERCHANT_ID));

        verify(notifications, never()).save(any(Notification.class));
    }

    @Test
    void deliversOnceForNewEvent() {
        when(processedEvents.existsById("evt_new")).thenReturn(false);
        when(processedEvents.saveAndFlush(any(ProcessedEvent.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(preferences.resolve(MERCHANT_ID, "payment.created"))
                .thenReturn(new MerchantPreferences(true, List.of(NoOpChannel.NAME)));
        when(templates.render(anyString(), any())).thenReturn("Payment created");
        when(notifications.save(any(Notification.class))).thenAnswer(invocation -> {
            Notification saved = invocation.getArgument(0);
            return saved;
        });
        when(notifications.findById(any(UUID.class))).thenAnswer(invocation -> Optional.of(new Notification(
                "notif_1",
                MERCHANT_ID,
                "evt_new",
                "payment.created",
                NoOpChannel.NAME,
                "merchant-" + MERCHANT_ID + "@notifications.local",
                "Payment received",
                NotificationStatus.PENDING)));

        service.handle(
                "payment.created",
                """
                {"event_id":"evt_new","merchant_id":"%s","transaction_id":"txn_1","amount_minor":"1000","currency":"USD"}
                """
                        .formatted(MERCHANT_ID));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notifications).save(captor.capture());
        assertThat(captor.getValue().getEventId()).isEqualTo("evt_new");
        verify(notifications).findById(any(UUID.class));
    }

    @Test
    void discardsEventsWithoutEventId() {
        service.handle("payment.created", "{\"merchant_id\":\"%s\"}".formatted(MERCHANT_ID));

        verify(notifications, never()).save(any(Notification.class));
        verify(processedEvents, never()).saveAndFlush(any(ProcessedEvent.class));
    }
}
