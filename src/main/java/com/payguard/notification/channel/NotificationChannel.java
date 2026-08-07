package com.payguard.notification.channel;

import com.payguard.notification.domain.Notification;

public interface NotificationChannel {

    String name();

    void deliver(Notification notification, String body);
}
