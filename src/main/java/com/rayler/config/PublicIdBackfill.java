package com.rayler.config;

import com.rayler.domain.license.*;
import com.rayler.domain.payment.*;
import com.rayler.domain.product.*;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;

/** Backfills stable Python-compatible UUID identifiers on rows created before the bridge columns existed. */
@Component
public class PublicIdBackfill implements ApplicationRunner {
    private final UserRepository users;
    private final LicenseRepository licenses;
    private final LicenseMemberRepository members;
    private final LicenseActivationRepository activations;
    private final DeviceFingerprintRepository devices;
    private final ProductReleaseRepository releases;
    private final PlanRepository plans;
    private final OrderRepository orders;
    private final OrderItemRepository orderItems;
    private final PaymentRepository payments;

    public PublicIdBackfill(UserRepository users, LicenseRepository licenses,
                            LicenseMemberRepository members, LicenseActivationRepository activations,
                            DeviceFingerprintRepository devices, ProductReleaseRepository releases,
                            PlanRepository plans, OrderRepository orders,
                            OrderItemRepository orderItems, PaymentRepository payments) {
        this.users = users; this.licenses = licenses; this.members = members; this.activations = activations;
        this.devices = devices; this.releases = releases; this.plans = plans; this.orders = orders;
        this.orderItems = orderItems; this.payments = payments;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        backfill(users, User::getExternalId, User::setExternalId);
        backfill(licenses, License::getExternalId, License::setExternalId);
        backfill(members, LicenseMember::getExternalId, LicenseMember::setExternalId);
        backfill(activations, LicenseActivation::getExternalId, LicenseActivation::setExternalId);
        backfill(devices, DeviceFingerprint::getExternalId, DeviceFingerprint::setExternalId);
        backfill(releases, ProductRelease::getExternalId, ProductRelease::setExternalId);
        backfill(plans, Plan::getExternalId, Plan::setExternalId);
        backfill(orders, Order::getExternalId, Order::setExternalId);
        backfill(orderItems, OrderItem::getExternalId, OrderItem::setExternalId);
        backfill(payments, Payment::getExternalId, Payment::setExternalId);
    }

    private static <T> void backfill(JpaRepository<T, Long> repository,
                                    Function<T, String> read,
                                    BiConsumer<T, String> write) {
        List<T> rows = repository.findAll();
        boolean changed = false;
        for (T row : rows) {
            String id = read.apply(row);
            if (id == null || id.isBlank()) {
                write.accept(row, UUID.randomUUID().toString().replace("-", ""));
                changed = true;
            }
        }
        if (changed) repository.saveAll(rows);
    }
}
