package com.rayler.notification;

import com.rayler.domain.license.License;
import com.rayler.domain.license.LicenseRepository;
import com.rayler.domain.product.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class LicenseExpiryNotificationJob {
    private static final Logger log = LoggerFactory.getLogger(LicenseExpiryNotificationJob.class);
    private final LicenseRepository licenses;
    private final ProductRepository products;
    private final NotificationService notifications;

    public LicenseExpiryNotificationJob(LicenseRepository licenses, ProductRepository products, NotificationService notifications) {
        this.licenses = licenses; this.products = products; this.notifications = notifications;
    }

    /** Daily reminders at ~72h and ~24h before expiry; a unique dedupe key prevents repeat notices. */
    @Scheduled(cron = "0 0 9 * * *", zone = "UTC")
    public void notifyUpcomingExpirations() {
        Instant now = Instant.now();
        notifyWindow(now.plusSeconds(72 * 3600L), now.plusSeconds(96 * 3600L), "license_expiry_3d", "یادآوری انقضای لایسنس",
                "حدود سه روز تا پایان اعتبار یکی از لایسنس‌های شما باقی مانده است.");
        notifyWindow(now.plusSeconds(24 * 3600L), now.plusSeconds(48 * 3600L), "license_expiry_1d", "یادآوری انقضای نزدیک لایسنس",
                "حدود یک روز تا پایان اعتبار یکی از لایسنس‌های شما باقی مانده است.");
    }

    private void notifyWindow(Instant from, Instant to, String type, String title, String body) {
        for (License license : licenses.findByStatusAndExpiresAtBetween("active", from, to)) {
            if (license.getOwnerUserId() == null) continue;
            String productName = products.findById(license.getProductId()).map(p -> p.getDisplayName()).orElse("محصول شما");
            try {
                notifications.sendOnce(license.getOwnerUserId(), type, title,
                        body + " محصول: " + productName + " | شناسه لایسنس: " + license.getExternalId(),
                        "/account/licenses", true, type + ":" + license.getExternalId());
            } catch (RuntimeException e) {
                log.warn("Could not create expiry notification for license {}", license.getExternalId());
            }
        }
    }
}
