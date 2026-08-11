package com.payguard.notification.channel;

import com.payguard.notification.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Records a notification without sending it anywhere.
 *
 * <p>Registered in every profile, not just {@code local}. {@link
 * com.payguard.notification.service.PreferenceService} degrades to the LOG channel when it cannot
 * confirm a merchant's consent, and {@code NotificationService.resolveChannel} uses it as the
 * terminal fallback — with this bean absent outside {@code local}, both of those paths resolved to
 * the email channel instead and sent the very message they were trying to withhold.
 */
@Component
@Order(NoOpChannel.ORDER)
public class NoOpChannel implements NotificationChannel {

    /** Last, so a merchant's real channel preference always wins the ordered lookup. */
    static final int ORDER = 1000;

    public static final String NAME = "LOG";

    private static final Logger log = LoggerFactory.getLogger(NoOpChannel.class);

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public void deliver(Notification notification, String body) {
        log.info(
                "LOCAL notification merchant={} event={} subject={} body={}",
                notification.getMerchantId(),
                notification.getEventId(),
                notification.getSubject(),
                body.replace('\n', ' '));
    }
}
