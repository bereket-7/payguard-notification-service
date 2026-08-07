package com.payguard.notification.repository;

import com.payguard.notification.domain.Notification;
import com.payguard.notification.domain.NotificationStatus;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    List<Notification> findByMerchantIdOrderByCreatedAtDesc(String merchantId);

    List<Notification> findByMerchantIdAndStatusOrderByCreatedAtDesc(String merchantId, NotificationStatus status);
}
