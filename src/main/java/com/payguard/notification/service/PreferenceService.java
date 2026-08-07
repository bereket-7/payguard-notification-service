package com.payguard.notification.service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

@Service
public class PreferenceService {

    public static final String INTERNAL_TOKEN_HEADER = "X-PayGuard-Internal-Token";

    private final RestClient userService;
    private final Duration cacheTtl;
    private final String internalServiceToken;
    private final Map<String, CachedPreferences> cache = new ConcurrentHashMap<>();

    public PreferenceService(
            RestClient.Builder builder,
            @Value("${payguard.user-service.base-url:http://localhost:8086}") String userServiceUrl,
            @Value("${payguard.preferences.cache-ttl-seconds:60}") long cacheTtlSeconds,
            @Value("${payguard.internal.service-token:}") String internalServiceToken) {
        this.userService = builder.baseUrl(userServiceUrl).build();
        this.cacheTtl = Duration.ofSeconds(cacheTtlSeconds);
        this.internalServiceToken = internalServiceToken;
    }

    public MerchantPreferences resolve(String merchantId, String topic) {
        CachedPreferences cached = cache.get(merchantId);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.preferences();
        }
        try {
            RestClient.RequestHeadersSpec<?> request = userService.get()
                    .uri("/internal/v1/merchants/{id}/notification-preferences", UUID.fromString(merchantId));
            if (StringUtils.hasText(internalServiceToken)) {
                request = request.header(INTERNAL_TOKEN_HEADER, internalServiceToken);
            }
            MerchantPreferences preferences = request.retrieve().body(MerchantPreferences.class);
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
