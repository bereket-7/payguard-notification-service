package com.payguard.notification.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

@Service
public class TemplateService {

    private final TemplateEngine templateEngine;

    public TemplateService(TemplateEngine templateEngine) {
        this.templateEngine = templateEngine;
    }

    public String render(String topic, JsonNode event) {
        String template = switch (topic) {
            case "payment.created" -> "payment-created";
            case "payment.completed" -> "payment-completed";
            case "payment.failed" -> "payment-failed";
            case "payment.held" -> "payment-held";
            case "fraud.alert.high", "fraud.alert.medium" -> "fraud-alert";
            case "reconciliation.completed" -> "reconciliation-completed";
            default -> "generic-event";
        };
        Context context = new Context();
        Map<String, Object> variables = new HashMap<>();
        event.fields().forEachRemaining(entry -> variables.put(entry.getKey(), entry.getValue().asText()));
        context.setVariables(variables);
        context.setVariable("topic", topic);
        return templateEngine.process(template, context);
    }
}
