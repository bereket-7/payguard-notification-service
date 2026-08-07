package com.payguard.notification.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class PreferenceService {

    private final RestClient userService;
    private final Duration cacheTtl;
    private final Map<String, CachedPreferences> cache = new ConcurrentHashMap<>();

    public PreferenceService(
            RestClient.Builder builder,
            @Value("${payguard.user-service.base-url:http://localhost:8086}") String userServiceUrl,
            @Value("${payguard.preferences.cache-ttl-seconds:60}") long cacheTtlSeconds) {
        this.userService = builder.baseUrl(userServiceUrl).build();
        this.cacheTtl = Duration.ofSeconds(cacheTtlSeconds);
    }

    public MerchantPreferences resolve(String merchantId, String topic) {
        CachedPreferences cached = cache.get(merchantId);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.preferences();
        }
        try {
            MerchantPreferences preferences = userService.get()
                    .uri("/internal/v1/merchants/{id}/notification-preferences", merchantId)
                    .retrieve()
                    .body(MerchantPreferences.class);
            if (preferences != null) {
                cache.put(merchantId, new CachedPreferences(preferences, Instant.now().plus(cacheTtl)));
                return preferences;
            }
        } catch (Exception ignored) {
            // fall through to high-severity default
        }
        return fallbackForUnavailableService(topic);
    }

    private MerchantPreferences fallbackForUnavailableService(String topic) {
        if (topic.startsWith("fraud.alert.high")) {
            return new MerchantPreferences(true, List.of("EMAIL", "LOG"));
        }
        return new MerchantPreferences(true, List.of("LOG"));
    }

    public record MerchantPreferences(boolean enabled, List<String> channels) {
    }

    private record CachedPreferences(MerchantPreferences preferences, Instant expiresAt) {
    }
}
