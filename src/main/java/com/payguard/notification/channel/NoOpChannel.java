package com.payguard.notification.channel;

import com.payguard.notification.domain.Notification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("local")
public class NoOpChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(NoOpChannel.class);

    @Override
    public String name() {
        return "LOG";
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
