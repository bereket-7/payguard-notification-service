package com.payguard.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

class TemplateServiceTest {

    private TemplateService templates;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode("HTML");
        TemplateEngine engine = new TemplateEngine();
        engine.setTemplateResolver(resolver);
        templates = new TemplateService(engine);
    }

    @Test
    void rendersPaymentCreatedTemplate() throws Exception {
        var event = new ObjectMapper()
                .readTree("""
                {"transaction_id":"txn_1","merchant_id":"mer_1","amount_minor":"1000","currency":"USD"}
                """);

        String body = templates.render("payment.created", event);

        assertThat(body).contains("txn_1");
    }

    @Test
    void rendersFraudAlertTemplate() throws Exception {
        var event = new ObjectMapper()
                .readTree("""
                {"transaction_id":"txn_2","merchant_id":"mer_1","severity":"HIGH"}
                """);

        String body = templates.render("fraud.alert.high", event);

        assertThat(body).isNotBlank();
    }
}
