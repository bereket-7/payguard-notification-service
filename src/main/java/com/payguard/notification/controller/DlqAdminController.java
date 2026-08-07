package com.payguard.notification.controller;

import com.payguard.notification.service.NotificationService;
import java.util.Map;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/v1/dlq")
public class DlqAdminController {

    private final NotificationService notificationService;

    public DlqAdminController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @PostMapping("/{topic}/replay")
    public Map<String, String> replay(@PathVariable String topic, @RequestBody String payload) {
        notificationService.handle(topic.replace(".dlq", ""), payload);
        return Map.of("status", "replayed", "topic", topic);
    }
}
