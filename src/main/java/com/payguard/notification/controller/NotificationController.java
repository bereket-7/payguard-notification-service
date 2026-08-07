package com.payguard.notification.controller;

import com.payguard.notification.domain.Notification;
import com.payguard.notification.domain.NotificationStatus;
import com.payguard.notification.service.NotificationService;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v1/notifications")
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    @GetMapping
    public List<Notification> list(
            @RequestParam(required = false) NotificationStatus status, @AuthenticationPrincipal Jwt jwt) {
        String merchantId = jwt.getClaimAsString("merchant_id");
        if (merchantId == null) {
            throw new org.springframework.security.access.AccessDeniedException("merchant_id claim is required");
        }
        return notifications.listByMerchant(merchantId, status);
    }
}
