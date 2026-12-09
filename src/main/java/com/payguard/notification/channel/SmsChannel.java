package com.payguard.notification.channel;

import com.payguard.notification.domain.Notification;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * SMS delivery channel. When no provider URL is configured this is a counted no-op so preference
 * flags referencing SMS never throw.
 */
@Component
@Order(200)
public class SmsChannel implements NotificationChannel {

    public static final String NAME = "SMS";

    private static final Logger log = LoggerFactory.getLogger(SmsChannel.class);

    private final RestClient client;
    private final String baseUrl;
    private final String token;
    private final Counter noopCounter;
    private final Counter sentCounter;

    public SmsChannel(
            RestClient.Builder builder,
            MeterRegistry meterRegistry,
            @Value("${payguard.sms.base-url:}") String baseUrl,
            @Value("${payguard.sms.token:}") String token) {
        this.baseUrl = baseUrl;
        this.token = token;
        this.client = builder.build();
        this.noopCounter = Counter.builder("notification.sms.noop")
                .description("SMS preference selected but no provider configured")
                .register(meterRegistry);
        this.sentCounter = Counter.builder("notification.sms.sent")
                .description("SMS messages handed to the configured provider")
                .register(meterRegistry);
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void deliver(Notification notification, String body) {
        if (!StringUtils.hasText(baseUrl)) {
            noopCounter.increment();
            log.info(
                    "SMS no-op for merchant={} event={} (payguard.sms.base-url unset)",
                    notification.getMerchantId(),
                    notification.getEventId());
            return;
        }
        RestClient.RequestBodySpec request = client.post().uri(baseUrl + "/messages");
        if (StringUtils.hasText(token)) {
            request = request.header("Authorization", "Bearer " + token);
        }
        request.body(Map.of(
                        "to", notification.getRecipient() == null ? "" : notification.getRecipient(),
                        "body", body,
                        "notification_id", notification.getNotificationId()))
                .retrieve()
                .toBodilessEntity();
        sentCounter.increment();
    }
}
