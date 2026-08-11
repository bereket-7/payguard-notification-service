package com.payguard.notification.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

/**
 * Resolves a merchant's notification preferences from the user service.
 *
 * <p>Three things here are deliberate and were previously wrong.
 *
 * <p><b>The fallback fails closed.</b> When the user service was unreachable the old code returned
 * {@code enabled = true} for every topic, so an outage turned into PayGuard emailing merchants who
 * had explicitly opted out — a consent violation the merchant cannot undo, caused by an
 * infrastructure fault they never see. "We could not confirm you want this" has to mean silence. The
 * one exception is high-severity fraud, a security notification a merchant cannot meaningfully opt
 * out of; even that degrades to LOG, which records the intent without contacting anyone.
 *
 * <p><b>The client has timeouts.</b> A {@code RestClient.Builder} with no request factory inherits
 * the JDK default of no read timeout, so a hung user service parked a Kafka consumer thread
 * indefinitely and stalled the whole partition instead of failing fast.
 *
 * <p><b>The cache is bounded.</b> See {@link #boundedCache(int)}.
 */
@Service
public class PreferenceService {

    private static final Logger log = LoggerFactory.getLogger(PreferenceService.class);

    public static final String INTERNAL_TOKEN_HEADER = "X-PayGuard-Internal-Token";

    private final RestClient userService;
    private final Duration cacheTtl;
    private final String internalServiceToken;
    private final Map<String, CachedPreferences> cache;

    public PreferenceService(
            RestClient.Builder builder,
            @Value("${payguard.user-service.base-url:http://localhost:8086}") String userServiceUrl,
            @Value("${payguard.preferences.cache-ttl-seconds:60}") long cacheTtlSeconds,
            @Value("${payguard.preferences.cache-max-entries:10000}") int cacheMaxEntries,
            @Value("${payguard.user-service.connect-timeout-ms:1000}") long connectTimeoutMs,
            @Value("${payguard.user-service.read-timeout-ms:2000}") long readTimeoutMs,
            @Value("${payguard.internal.service-token:}") String internalServiceToken) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        this.userService = builder.baseUrl(userServiceUrl).requestFactory(requestFactory).build();
        this.cacheTtl = Duration.ofSeconds(cacheTtlSeconds);
        this.internalServiceToken = internalServiceToken;
        this.cache = boundedCache(cacheMaxEntries);
    }

    public MerchantPreferences resolve(String merchantId, String topic) {
        if (merchantId == null) {
            log.warn("Event on topic {} carried no merchant_id; suppressing", topic);
            return suppressed();
        }

        CachedPreferences cached = cache.get(merchantId);
        if (cached != null && cached.expiresAt().isAfter(Instant.now())) {
            return cached.preferences();
        }

        UUID merchantUuid;
        try {
            merchantUuid = UUID.fromString(merchantId);
        } catch (IllegalArgumentException ex) {
            // Previously this threw from inside the try and was caught as if the user service had
            // failed, so a malformed id silently became "notify anyway".
            log.warn("Event carried a non-UUID merchant_id '{}' on topic {}; suppressing", merchantId, topic);
            return suppressed();
        }

        try {
            RestClient.RequestHeadersSpec<?> request =
                    userService.get().uri("/internal/v1/merchants/{id}/notification-preferences", merchantUuid);
            if (StringUtils.hasText(internalServiceToken)) {
                request = request.header(INTERNAL_TOKEN_HEADER, internalServiceToken);
            }
            MerchantPreferences preferences = request.retrieve().body(MerchantPreferences.class);
            if (preferences != null) {
                cache.put(merchantId, new CachedPreferences(preferences, Instant.now().plus(cacheTtl)));
                return preferences;
            }
            log.warn("User service returned no preferences for merchant {}; suppressing", merchantId);
        } catch (Exception ex) {
            log.warn("Could not resolve preferences for merchant {} on topic {}", merchantId, topic, ex);
        }

        // A stale entry beats a guess: consent recorded a minute ago is real evidence, a hardcoded
        // default is not.
        if (cached != null) {
            log.info("Serving stale preferences for merchant {} while the user service is unavailable", merchantId);
            return cached.preferences();
        }
        return fallbackForUnavailableService(topic);
    }

    private MerchantPreferences fallbackForUnavailableService(String topic) {
        if (topic.startsWith("fraud.alert.high")) {
            // Security-critical, but still no email to an unconfirmed recipient.
            return new MerchantPreferences(true, List.of("LOG"));
        }
        return suppressed();
    }

    private MerchantPreferences suppressed() {
        return new MerchantPreferences(false, List.of());
    }

    /**
     * Access-ordered LRU with a hard cap.
     *
     * <p>The previous plain {@code ConcurrentHashMap} had no eviction whatsoever: an entry was
     * written on every miss and never removed, expired ones included — expiry was only consulted on
     * read. The map therefore grew with the platform's merchant count and stayed grown for the life
     * of the pod.
     */
    private static Map<String, CachedPreferences> boundedCache(int maxEntries) {
        return Collections.synchronizedMap(new LinkedHashMap<String, CachedPreferences>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, CachedPreferences> eldest) {
                return size() > maxEntries;
            }
        });
    }

    public record MerchantPreferences(boolean enabled, List<String> channels) {
    }

    private record CachedPreferences(MerchantPreferences preferences, Instant expiresAt) {
    }
}
