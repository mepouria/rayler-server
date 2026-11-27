package com.rayler.license;

import com.rayler.domain.license.*;
import com.rayler.domain.product.Plan;
import com.rayler.domain.product.PlanRepository;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.user.UserRepository;
import com.rayler.domain.user.User;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.LicenseException;
import com.rayler.exception.NotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class LicenseService {

    private final LicenseRepository licenses;
    private final LicenseDeviceRepository devices;
    private final ProductRepository products;
    private final PlanRepository plans;
    private final UserRepository users;
    private final SecureRandom random = new SecureRandom();
    private final LicenseMemberRepository members;
    private final LicenseActivationRepository activations;
    private final DeviceFingerprintRepository fingerprints;
    private final TrialClaimRepository trialClaims;
    public LicenseService(
            LicenseRepository licenses,
            LicenseDeviceRepository devices,
            ProductRepository products,
            PlanRepository plans,
            UserRepository users, LicenseMemberRepository members,
            LicenseActivationRepository activations, DeviceFingerprintRepository fingerprints,
            TrialClaimRepository trialClaims
    ) {
        this.licenses = licenses;
        this.devices = devices;
        this.products = products;
        this.plans = plans;
        this.users = users;
        this.members = members;
        this.activations = activations;
        this.fingerprints = fingerprints;
        this.trialClaims = trialClaims;
    }

    public List<Map<String, Object>> mine(Long userId) {
        Map<Long, License> visible = new LinkedHashMap<>();
        licenses.findByOwnerUserIdOrderByCreatedAtDesc(userId).forEach(l -> visible.put(l.getId(), l));
        for (LicenseMember membership : members.findByUserIdAndStatus(userId, "active")) {
            licenses.findById(membership.getLicenseId()).ifPresent(l -> visible.putIfAbsent(l.getId(), l));
        }
        return visible.values().stream()
                .sorted(java.util.Comparator.comparing(License::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .map(l -> {
                    Map<String,Object> m = licenseMapSnake(l);
                    // The owner/active member can always re-reveal the full key from their panel.
                    m.put("license_key", l.getLicenseKey());
                    m.put("licenseKey", l.getLicenseKey());
                    // previous key history is an admin-only field: never exposed to end users.
                    m.remove("previous_keys"); m.remove("previousKeys");
                    return m;
                })
                .toList();
    }

    @Transactional
    public Map<String, Object> adminCreate(Map<String, Object> body, String createdBy) {
        Long productId = ((Number) body.get("productId")).longValue();
        Product product = products.findById(productId).orElseThrow(() -> new NotFoundException("product_not_found"));

        Long planId = body.get("planId") == null ? null : ((Number) body.get("planId")).longValue();
        Plan plan = null;
        if (planId != null) {
            plan = plans.findById(planId).orElseThrow(() -> new NotFoundException("plan_not_found"));
        }

        Long ownerUserId = body.get("ownerUserId") == null ? null : ((Number) body.get("ownerUserId")).longValue();
        if (ownerUserId != null) {
            users.findById(ownerUserId).orElseThrow(() -> new NotFoundException("user_not_found"));
        }

        int maxHwid = body.get("maxHwid") != null
                ? ((Number) body.get("maxHwid")).intValue()
                : (plan != null ? plan.getMaxHwid() : 1);
        int seatLimit = body.get("seatLimit") != null
                ? ((Number) body.get("seatLimit")).intValue()
                : (plan != null ? plan.getSeatQuantity() : 1);

        Instant expiresAt = null;
        if (body.get("expiresAt") != null) {
            expiresAt = Instant.parse(String.valueOf(body.get("expiresAt")));
        } else if (plan != null && plan.getDurationSeconds() != null) {
            expiresAt = Instant.now().plusSeconds(plan.getDurationSeconds());
        }

        String key = LicenseKeyCodec.generate("RC");
        // explicit admin override wins; an empty override ("[]" / blank) = full access
        String featuresJson;
        if (body.containsKey("features") || body.containsKey("featuresJson")) {
            Object override = body.getOrDefault("features", body.get("featuresJson"));
            String raw = override == null ? "" : String.valueOf(override).trim();
            if (raw.isEmpty() || raw.equals("[]")) {
                featuresJson = "[]";
            } else if (raw.startsWith("[")) {
                featuresJson = raw;
            } else {
                featuresJson = featuresJson(java.util.Arrays.stream(raw.split(","))
                        .map(String::trim).filter(s -> !s.isEmpty()).toList());
            }
        } else {
            featuresJson = plan == null ? "[]" : plan.getFeaturesJson();
        }
        License license = License.builder()
                .productId(productId)
                .planId(planId)
                .ownerUserId(ownerUserId)
                .licenseKey(key)
                .licenseKeyHash(LicenseKeyCodec.hash(key))
                .keyPrefix("RC")
                .status("active")
                .maxHwid(maxHwid)
                .purchasedSeats(seatLimit)
                .seatLimit(seatLimit)
                .featuresJson(featuresJson == null || featuresJson.isBlank() ? "[]" : featuresJson)
                .startsAt(null)
                .expiresAt(expiresAt)
                .note(body.get("note") == null ? null : String.valueOf(body.get("note")))
                .source(String.valueOf(body.getOrDefault("source", "manual")))
                .createdBy(createdBy)
                .build();

        License saved = licenses.save(license);
        Map<String, Object> result = licenseMap(saved);
        result.put("licenseKey", key); // show the raw key once, only in the create response
        return result;
    }

    @Transactional
    public Map<String, Object> activate(String licenseKey, String hwid, String deviceName, Long userId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new LicenseException("license_not_found"));

        if (!"active".equals(license.getStatus())) {
            throw new LicenseException("license_not_active");
        }
        if (license.getExpiresAt() != null && license.getExpiresAt().isBefore(Instant.now())) {
            license.setStatus("expired");
            licenses.save(license);
            throw new LicenseException("license_expired");
        }
        if (license.getOwnerUserId() != null && !license.getOwnerUserId().equals(userId)) {
            throw new LicenseException("license_owner_mismatch");
        }
        // bind owner on first activation if unbound
        if (license.getOwnerUserId() == null) {
            license.setOwnerUserId(userId);
            licenses.save(license);
        }

        var existing = devices.findByLicenseIdAndHwid(license.getId(), hwid);
        if (existing.isPresent()) {
            LicenseDevice d = existing.get();
            if (!"active".equals(d.getStatus())) {
                throw new LicenseException("device_revoked");
            }
            d.setLastSeenAt(Instant.now());
            if (deviceName != null) d.setDeviceName(deviceName);
            devices.save(d);
            return activationResult(license, d);
        }

        long activeCount = devices.countByLicenseIdAndStatus(license.getId(), "active");
        if (activeCount >= license.getMaxHwid()) {
            throw new LicenseException("hwid_limit_reached");
        }

        LicenseDevice device = devices.save(LicenseDevice.builder()
                .licenseId(license.getId())
                .hwid(hwid)
                .deviceName(deviceName)
                .status("active")
                .boundAt(Instant.now())
                .lastSeenAt(Instant.now())
                .build());

        return activationResult(license, device);
    }

    public List<Map<String, Object>> adminListByProduct(Long productId) {
        return licenses.findByProductIdOrderByCreatedAtDesc(productId).stream().map(this::licenseMap).toList();
    }

    @Transactional
    public Map<String, Object> adminSetStatus(Long licenseId, String status) {
        License license = licenses.findById(licenseId).orElseThrow(() -> new NotFoundException("license_not_found"));
        license.setStatus(status);
        return licenseMap(licenses.save(license));
    }

    // ---------------------------------------------------------------------
    // Admin API parity with Python /v1/admin/licenses/*
    // ---------------------------------------------------------------------

    @Transactional
    public Map<String, Object> adminCreateCustom(Map<String, Object> body, String createdBy) {
        String productCode = first(body, "product_id", "productId", "productCode");
        var product = products.findByCode(productCode)
                .orElseGet(() -> {
                    try { return products.findById(Long.valueOf(productCode)).orElse(null); }
                    catch (Exception ignored) { return null; }
                });
        if (product == null) throw new NotFoundException("product_not_found");
        if (!"active".equals(product.getStatus())) throw new LicenseException("product_not_active");

        Long ownerId = null;
        Object explicitOwner = body.getOrDefault("owner_account_id", body.getOrDefault("owner_user_id", body.get("ownerUserId")));
        if (explicitOwner != null && !String.valueOf(explicitOwner).isBlank()) ownerId = resolveUserId(String.valueOf(explicitOwner));
        String ownerEmail = first(body, "owner_email", "ownerEmail");
        String ownerPhone = first(body, "owner_phone", "ownerPhone");
        int ownerIdentifiers = (ownerId == null ? 0 : 1) + (ownerEmail == null ? 0 : 1) + (ownerPhone == null ? 0 : 1);
        if (ownerIdentifiers > 1) throw new IllegalArgumentException("provide_only_one_owner_identifier");
        if (ownerId == null && ownerEmail != null) ownerId = users.findByEmailIgnoreCase(ownerEmail).map(User::getUserId).orElseThrow(() -> new NotFoundException("user_not_found"));
        if (ownerId == null && ownerPhone != null) ownerId = users.findByPhone(ownerPhone).map(User::getUserId).orElseThrow(() -> new NotFoundException("user_not_found"));
        if (ownerId != null && !users.existsById(ownerId)) throw new NotFoundException("user_not_found");

        int seats = integer(body, 1, "seats", "seat_limit", "seatLimit");
        if (seats < 1 || seats > 10) throw new LicenseException("invalid_seat_quantity");
        boolean lifetime = Boolean.parseBoolean(String.valueOf(body.getOrDefault("lifetime", false)));
        Long durationSeconds = null;
        Instant absoluteExpiry = null;
        if (!lifetime && body.containsKey("expires_at")) {
            Object rawExpiry = body.get("expires_at");
            if (rawExpiry != null) {
                absoluteExpiry = Instant.parse(String.valueOf(rawExpiry));
                if (!absoluteExpiry.isAfter(Instant.now())) throw new LicenseException("expires_at_must_be_in_future");
            }
        } else if (!lifetime) {
            String[] unitKeys = {"duration_seconds", "duration_minutes", "duration_hours", "duration_days", "duration_months"};
            long[] multipliers = {1, 60, 3600, 86400, 30L * 86400};
            int selected = -1;
            for (int i = 0; i < unitKeys.length; i++) if (body.containsKey(unitKeys[i])) {
                if (selected != -1) throw new IllegalArgumentException("provide_only_one_duration_field");
                selected = i;
            }
            if (selected >= 0 && body.get(unitKeys[selected]) != null) {
                long rawDuration = Long.parseLong(String.valueOf(body.get(unitKeys[selected])));
                if (rawDuration < 0) throw new LicenseException("duration_seconds_invalid");
                durationSeconds = Math.multiplyExact(rawDuration, multipliers[selected]);
            }
        }
        Instant expiry = absoluteExpiry != null ? absoluteExpiry : (durationSeconds != null && durationSeconds > 0 ? Instant.now().plusSeconds(durationSeconds) : null);
        String featureJson = featuresJson(body.getOrDefault("features", body.get("featuresJson")));
        String key = LicenseKeyCodec.generate("RC");
        License license = License.builder().productId(product.getId()).ownerUserId(ownerId)
                .licenseKey(key).licenseKeyHash(LicenseKeyCodec.hash(key)).keyPrefix("RC")
                .status("active").maxHwid(integer(body, 1, "max_hwid", "maxHwid"))
                .purchasedSeats(seats).seatLimit(seats).featuresJson(featureJson)
                .expiresAt(expiry).note(first(body, "note")).source("admin")
                .planSnapshotJson("{\"type\":\"custom\",\"duration_seconds\":" + (durationSeconds == null ? "null" : durationSeconds) + ",\"seats\":" + seats + ",\"features\":" + featureJson + "}")
                .policySnapshotJson("{\"max_seat_cap\":10}")
                .createdBy(createdBy).build();
        License saved = licenses.save(license);
        Map<String,Object> result = licenseMap(saved);
        result.put("ok", true); result.put("license_key", key); result.put("license_id", saved.getExternalId());
        result.put("database_id", saved.getId());
        result.put("product_id", product.getCode()); result.put("owner_account_id", ownerId == null ? null : users.findById(ownerId).map(User::getExternalId).orElse(String.valueOf(ownerId)));
        result.put("purchased_seats", seats); result.put("seat_limit", seats);
        result.put("lifetime", expiry == null);
        return result;
    }

    public Map<String, Object> adminListFiltered(String productIdentifier, String status, String source,
                                                  String ownerId, String ownerEmail, String q, int limit, int offset) {
        Long productId = null;
        if (productIdentifier != null && !productIdentifier.isBlank()) {
            try { productId = products.findById(Long.valueOf(productIdentifier)).map(p -> p.getId()).orElse(null); }
            catch (NumberFormatException ignored) { }
            if (productId == null) productId = products.findByCode(productIdentifier).map(p -> p.getId()).orElseThrow(() -> new NotFoundException("product_not_found"));
        }
        Long selectedOwner = ownerId == null || ownerId.isBlank() ? null : resolveUserId(ownerId);
        if (ownerEmail != null && !ownerEmail.isBlank()) {
            Long emailOwner = users.findByEmailIgnoreCase(ownerEmail.trim()).map(User::getUserId).orElse(-1L);
            if (selectedOwner != null && !selectedOwner.equals(emailOwner)) selectedOwner = -1L;
            else selectedOwner = emailOwner;
        }
        int safeLimit = Math.max(1, Math.min(limit, 200));
        int safeOffset = Math.max(0, offset);
        Page<License> page = licenses.searchAdminFiltered(
                productId,
                selectedOwner,
                status == null || status.isBlank() ? null : status.trim(),
                source == null || source.isBlank() ? null : source.trim(),
                q == null || q.isBlank() ? null : q.trim(),
                PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.by(Sort.Direction.DESC, "createdAt"))
        );
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("total", page.getTotalElements()); out.put("limit", safeLimit); out.put("offset", safeOffset);
        out.put("items", page.getContent().stream().map(this::licenseMapSnake).toList());
        return out;
    }

    public Map<String,Object> adminDetails(String licenseIdentifier) {
        License license = requireLicense(licenseIdentifier);
        return adminDetails(license.getId());
    }

    public Map<String,Object> adminDetails(Long licenseId) {
        License license = licenses.findById(licenseId).orElseThrow(() -> new NotFoundException("license_not_found"));
        List<Map<String,Object>> memberRows = members.findByLicenseId(licenseId).stream()
                .sorted(java.util.Comparator.comparing(LicenseMember::getInvitedAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .map(m -> {
                    User user = users.findById(m.getUserId()).orElse(null);
                    Map<String,Object> x = new LinkedHashMap<>();
                    x.put("id", m.getExternalId()); x.put("database_id", m.getId()); x.put("account_id", users.findById(m.getUserId()).map(User::getExternalId).orElse(String.valueOf(m.getUserId())));
                    x.put("email", user == null ? null : user.getEmail());
                    x.put("phone", user == null ? null : user.getPhone());
                    x.put("role", m.getRole()); x.put("status", m.getStatus());
                    x.put("invited_at", m.getInvitedAt() == null ? null : m.getInvitedAt().toString());
                    x.put("accepted_at", m.getAcceptedAt() == null ? null : m.getAcceptedAt().toString());
                    return x;
                }).toList();
        List<Map<String,Object>> activationRows = activations.findByLicenseId(licenseId).stream()
                .sorted(java.util.Comparator.comparing(LicenseActivation::getActivatedAt, java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .map(a -> {
                    var d = fingerprints.findById(a.getDeviceId()).orElse(null);
                    Map<String,Object> x = new LinkedHashMap<>();
                    x.put("id", a.getExternalId()); x.put("database_id", a.getId());
                    x.put("device_id", d == null ? String.valueOf(a.getDeviceId()) : d.getExternalId());
                    User activationUser = a.getMemberUserId() == null ? null : users.findById(a.getMemberUserId()).orElse(null);
                    x.put("member_account_id", a.getMemberUserId() == null ? null : activationUser == null ? String.valueOf(a.getMemberUserId()) : activationUser.getExternalId());
                    x.put("account_phone", activationUser == null ? null : activationUser.getPhone());
                    x.put("account_email", activationUser == null ? null : activationUser.getEmail());
                    x.put("fingerprint_hash", d == null ? null : d.getFingerprintHash());
                    x.put("status", a.getStatus()); x.put("machine_name", a.getMachineName());
                    x.put("os_version", a.getOsVersion()); x.put("client_version", a.getClientVersion());
                    x.put("activated_at", a.getActivatedAt() == null ? null : a.getActivatedAt().toString());
                    x.put("last_seen_at", a.getLastSeenAt() == null ? null : a.getLastSeenAt().toString());
                    x.put("released_at", a.getReleasedAt() == null ? null : a.getReleasedAt().toString());
                    return x;
                }).toList();
        Map<String,Object> licenseBody = licenseMapSnake(license);
        licenseBody.put("license_key", license.getLicenseKey());
        licenseBody.put("licenseKey", license.getLicenseKey());
        User owner = license.getOwnerUserId() == null ? null : users.findById(license.getOwnerUserId()).orElse(null);
        licenseBody.put("owner_account_id", owner == null ? null : owner.getExternalId());
        licenseBody.put("owner_username", owner == null ? null : owner.getUsername());
        licenseBody.put("owner_email", owner == null ? null : owner.getEmail());
        licenseBody.put("owner_phone", owner == null ? null : owner.getPhone());
        licenseBody.put("remaining_seconds", license.getExpiresAt() == null ? null : Math.max(0, java.time.Duration.between(Instant.now(), license.getExpiresAt()).getSeconds()));
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("license", licenseBody);
        result.put("members", memberRows);
        result.put("activations", activationRows);
        result.put("member_count", memberRows.size());
        result.put("activation_count", activationRows.size());
        result.put("active_activation_count", activationRows.stream().filter(a -> "active".equals(a.get("status"))).count());
        result.put("suspended_activation_count", activationRows.stream().filter(a -> "suspended".equals(a.get("status"))).count());
        result.put("account_count", activationRows.stream().map(a -> a.get("member_account_id")).filter(java.util.Objects::nonNull).distinct().count());
        result.put("hwid_count", activationRows.stream().map(a -> a.get("device_id")).filter(java.util.Objects::nonNull).distinct().count());
        result.put("last_used_at", activationRows.stream().map(a -> a.get("last_seen_at")).filter(java.util.Objects::nonNull)
                .map(String::valueOf).max(String::compareTo).orElse(null));
        return result;
    }

    /** Updates the feature allow-list for a single license without changing the plan or seat policy. */
    @Transactional
    public Map<String,Object> adminSetFeatures(String licenseIdentifier, Object rawFeatures) {
        License license = requireLicenseForUpdate(licenseIdentifier);
        List<String> values;
        if (rawFeatures == null) {
            values = List.of();
        } else if (rawFeatures instanceof List<?> list) {
            values = list.stream().filter(java.util.Objects::nonNull).map(String::valueOf)
                    .map(String::trim).filter(v -> !v.isBlank()).distinct().toList();
        } else {
            String raw = String.valueOf(rawFeatures);
            values = java.util.Arrays.stream(raw.split("[,\\R;]+"))
                    .map(String::trim).filter(v -> !v.isBlank()).distinct().toList();
        }
        if (values.size() > 100 || values.stream().anyMatch(v -> v.length() > 64 || !v.matches("[A-Za-z0-9_.:-]+"))) {
            throw new IllegalArgumentException("invalid_license_features");
        }
        license.setFeaturesJson(featuresJson(values));
        licenses.save(license);
        return adminDetails(license.getId());
    }

    /** Suspends or re-enables a member account on this license only (does not affect their other licenses). */
    @Transactional
    public Map<String,Object> adminSetMemberStatus(String licenseIdentifier, String memberIdentifier, String status) {
        if (!List.of("active", "suspended").contains(status)) throw new IllegalArgumentException("invalid_member_status");
        License license = requireLicenseForUpdate(licenseIdentifier);
        LicenseMember member = members.findByExternalIdAndLicenseId(memberIdentifier, license.getId()).orElseGet(() -> {
            try {
                Long id = Long.valueOf(memberIdentifier);
                return members.findById(id).filter(row -> row.getLicenseId().equals(license.getId())).orElse(null);
            } catch (NumberFormatException ignored) { return null; }
        });
        if (member == null) throw new NotFoundException("license_member_not_found");
        if ("owner".equals(member.getRole())) throw new IllegalArgumentException("license_owner_member_cannot_be_suspended");
        if ("removed".equals(member.getStatus())) throw new IllegalArgumentException("license_member_already_removed");
        member.setStatus(status);
        members.save(member);
        return adminDetails(license.getId());
    }

    /** Suspends or re-enables one account/HWID activation on this license only. */
    @Transactional
    public Map<String,Object> adminSetActivationStatus(String licenseIdentifier, String activationIdentifier, String status) {
        if (!List.of("active", "suspended").contains(status)) throw new IllegalArgumentException("invalid_activation_status");
        License license = requireLicenseForUpdate(licenseIdentifier);
        LicenseActivation activation = activations.findByExternalIdAndLicenseId(activationIdentifier, license.getId())
                .orElseGet(() -> {
                    try { return activations.findByIdAndLicenseId(Long.valueOf(activationIdentifier), license.getId()).orElse(null); }
                    catch (NumberFormatException ignored) { return null; }
                });
        if (activation == null) throw new NotFoundException("license_activation_not_found");
        if (activation.getReleasedAt() != null || "released".equals(activation.getStatus())) {
            throw new IllegalArgumentException("license_activation_already_released");
        }
        activation.setStatus(status);
        activations.save(activation);
        return adminDetails(license.getId());
    }

    @Transactional
    public Map<String,Object> adminChangeStatusByKey(String rawKey, String status, String reason) {
        License license = findLicenseByKey(rawKey).orElseThrow(() -> new NotFoundException("license_not_found"));
        return adminChangeStatus(license.getId(), status, reason);
    }

    @Transactional
    public Map<String,Object> adminExtendByKey(String rawKey, Long seconds) {
        License license = findLicenseByKey(rawKey).orElseThrow(() -> new NotFoundException("license_not_found"));
        return adminExtend(license.getId(), seconds);
    }

    @Transactional
    public Map<String,Object> adminChangeStatus(String licenseIdentifier, String status, String reason) {
        License license = requireLicenseForUpdate(licenseIdentifier);
        return adminChangeStatus(license.getId(), status, reason);
    }

    @Transactional
    public Map<String,Object> adminChangeStatus(Long id, String status, String reason) {
        if (!List.of("active","suspended","revoked").contains(status)) throw new LicenseException("invalid_license_status");
        License license = licenses.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("license_not_found"));
        String old = license.getStatus();
        if (old.equals(status)) return Map.of("ok", true, "unchanged", true, "status", old);
        if ("active".equals(status) && license.getExpiresAt() != null && !license.getExpiresAt().isAfter(Instant.now()))
            throw new LicenseException("license_expired");
        license.setStatus(status);
        if (reason != null && !reason.isBlank()) license.setNote(reason);
        if ("revoked".equals(status)) {
            activations.findByLicenseIdAndStatusOrderByLastSeenAtDesc(id,"active").forEach(a -> { a.setStatus("released"); a.setReleasedAt(Instant.now()); });
            devices.findByLicenseIdAndStatus(id,"active").forEach(d -> d.setStatus("inactive"));
        }
        Map<String,Object> m = licenseMapSnake(licenses.save(license)); m.put("ok", true); m.put("old_status",old); m.put("new_status",status); return m;
    }

    @Transactional
    public Map<String,Object> adminSeatLimit(String licenseIdentifier, int value) {
        License license = requireLicenseForUpdate(licenseIdentifier);
        return adminSeatLimit(license.getId(), value);
    }

    @Transactional
    public Map<String,Object> adminSeatLimit(Long id, int value) {
        License license = licenses.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("license_not_found"));
        int used = countAssignedSeats(license);
        if (value < 1 || value > 10) throw new LicenseException("maximum_allowed_seats_10");
        // A lower limit can always be raised back up to the purchased amount.
        if (value > license.getPurchasedSeats()) throw new LicenseException("seat_limit_exceeds_purchased");
        if (value < used) throw new LicenseException("seat_limit_below_current_usage");
        license.setSeatLimit(value); licenses.save(license);
        Map<String,Object> m = new LinkedHashMap<>(); m.put("ok",true); m.put("seat_limit",value);
        m.put("purchased_seats",license.getPurchasedSeats()); m.put("seat_used",used); m.put("available_seats",value-used); return m;
    }

    /**
     * Superuser-only correction of the purchased seat ceiling. This exists for
     * license repairs: the purchased amount comes from the payment and must never
     * silently drift down, otherwise a lowered seat limit can never be restored.
     */
    @Transactional
    public Map<String,Object> adminSetPurchasedSeats(Long id, int value) {
        if (value < 1 || value > 10) throw new LicenseException("maximum_allowed_seats_10");
        License license = licenses.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("license_not_found"));
        int used = countAssignedSeats(license);
        license.setPurchasedSeats(value);
        if (license.getSeatLimit() > value) license.setSeatLimit(Math.max(value, Math.min(used, value)));
        licenses.save(license);
        Map<String,Object> m = new LinkedHashMap<>(); m.put("ok", true);
        m.put("purchased_seats", license.getPurchasedSeats()); m.put("seat_limit", license.getSeatLimit()); m.put("seat_used", used);
        return m;
    }

    @Transactional
    public Map<String,Object> adminExtend(String licenseIdentifier, Long seconds) {
        License license = requireLicenseForUpdate(licenseIdentifier);
        return adminExtend(license.getId(), seconds);
    }

    @Transactional
    public Map<String,Object> adminExtend(Long id, Long seconds) {
        if (seconds == null || seconds <= 0) throw new LicenseException("extension_duration_must_be_positive");
        License license = licenses.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("license_not_found"));
        if (license.getExpiresAt() == null) throw new LicenseException("lifetime_license_cannot_be_extended");
        Instant old = license.getExpiresAt(); Instant base = old.isAfter(Instant.now()) ? old : Instant.now();
        license.setExpiresAt(base.plusSeconds(seconds)); license.setStatus("active"); if (license.getStartsAt()==null) license.setStartsAt(Instant.now());
        licenses.save(license); Map<String,Object> m=new LinkedHashMap<>();m.put("ok",true);m.put("license_id",license.getExternalId());m.put("database_id",id);m.put("old_expires_at",old.toString());m.put("expires_at",license.getExpiresAt().toString());return m;
    }

    public Map<String,Object> adminMembers(String licenseIdentifier) {
        License license = requireLicense(licenseIdentifier);
        return adminMembers(license.getId());
    }

    public Map<String,Object> adminMembers(Long id) {
        License license = licenses.findById(id).orElseThrow(() -> new NotFoundException("license_not_found"));
        List<Map<String,Object>> rows = members.findByLicenseId(id).stream()
                .sorted(java.util.Comparator.comparing(LicenseMember::getInvitedAt, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())))
                .map(m -> {
                    User u = users.findById(m.getUserId()).orElse(null);
                    Map<String,Object> x = new LinkedHashMap<>();
                    x.put("id",m.getExternalId()); x.put("database_id",m.getId()); x.put("account_id",users.findById(m.getUserId()).map(User::getExternalId).orElse(String.valueOf(m.getUserId())));
                    x.put("email",u==null?null:u.getEmail()); x.put("phone",u==null?null:u.getPhone());
                    x.put("account_status",u==null?"deleted":u.getStatus());
                    x.put("role",m.getRole()); x.put("status",m.getStatus());
                    x.put("invited_at",m.getInvitedAt()==null?null:m.getInvitedAt().toString());
                    x.put("accepted_at",m.getAcceptedAt()==null?null:m.getAcceptedAt().toString());
                    return x;
                }).toList();
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("license_id", license.getExternalId()); result.put("database_id", id); result.put("seat_limit", license.getSeatLimit());
        result.put("seat_used", countAssignedSeats(license)); result.put("members", rows);
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String,Object> adminStats() {
        Map<String,Object> licenseStats = new LinkedHashMap<>();
        licenseStats.put("total", licenses.count());
        licenseStats.put("active", licenses.countByStatus("active"));
        licenseStats.put("suspended", licenses.countByStatus("suspended"));
        licenseStats.put("revoked", licenses.countByStatus("revoked"));

        Map<String,Object> stats = new LinkedHashMap<>();
        stats.put("accounts", Map.of("total", users.count()));
        stats.put("products", Map.of("total", products.countByStatus("active")));
        stats.put("licenses", licenseStats);
        stats.put("members", Map.of("active", members.countByStatus("active")));
        stats.put("activations", Map.of("active", activations.countByStatus("active")));
        stats.put("trials", Map.of("claimed", trialClaims.count()));
        return stats;
    }

    /** Database-backed user search (paginated) used by the admin account picker. */
    public Map<String,Object> adminSearchUsers(String query, int limit, int offset) {
        String q = query == null ? "" : query.trim();
        if (q.length() < 2) throw new IllegalArgumentException("search_query_required");
        int safeLimit = Math.max(1, Math.min(limit, 100));
        int safeOffset = Math.max(0, offset);
        Page<User> page = users.searchAdminUsers(q, null,
                PageRequest.of(safeOffset / safeLimit, safeLimit, Sort.by(Sort.Direction.DESC, "createdAt")));
        Map<String,Object> out = new LinkedHashMap<>();
        out.put("items", page.getContent().stream().map(u -> {
            Map<String,Object> m = new LinkedHashMap<>();
            m.put("id", u.getExternalId()); m.put("database_id", u.getUserId());
            m.put("email", u.getEmail()); m.put("phone", u.getPhone()); m.put("username", u.getUsername());
            m.put("status", u.getStatus()); m.put("is_admin", u.isAdmin() || u.isSuperAdmin());
            m.put("is_superuser", u.isSuperAdmin());
            m.put("created_at", u.getCreatedAt() == null ? null : u.getCreatedAt().toString());
            return m;
        }).toList());
        out.put("total", page.getTotalElements());
        out.put("limit", safeLimit);
        out.put("offset", safeOffset);
        return out;
    }


    /**
    * Admin action: rotates the license key. The previous key is archived into
    * the comma-separated previous_keys history (admin-only field) so it stays
    * searchable, and the new key is returned once in this response.
    */
    @Transactional
    public Map<String,Object> adminRotateKey(String licenseIdentifier, String reason) {
        License license = requireLicenseForUpdate(licenseIdentifier);
        String oldKey = license.getLicenseKey();
        String newKey = LicenseKeyCodec.generate(license.getKeyPrefix() == null ? "RC" : license.getKeyPrefix());
        if (oldKey != null && !oldKey.isBlank()) {
            String history = license.getPreviousKeys() == null || license.getPreviousKeys().isBlank()
                    ? ""
                    : license.getPreviousKeys().trim() + ",";
            license.setPreviousKeys(history + oldKey.trim());
        }
        license.setLicenseKey(newKey);
        license.setLicenseKeyHash(LicenseKeyCodec.hash(newKey));
        if (reason != null && !reason.isBlank()) license.setNote(reason);
        licenses.save(license);
        Map<String,Object> m = licenseMapSnake(license);
        m.put("ok", true);
        m.put("license_key", newKey);
        m.put("previous_key", oldKey);
        return m;
    }

    private int countAssignedSeats(License license) {
        int ownerCount = license.getOwnerUserId() == null ? 0 : 1;
        int sharedMembers = (int) members.findByLicenseIdAndStatus(license.getId(), "active").stream()
                .filter(m -> !"owner".equals(m.getRole()))
                .filter(m -> !m.getUserId().equals(license.getOwnerUserId()))
                .count();
        return ownerCount + sharedMembers;
    }

    private Map<String,Object> licenseMapSnake(License l) {
        Map<String,Object> m=licenseMap(l); m.put("license_id",l.getExternalId());m.put("database_id",l.getId());m.put("product_id",products.findById(l.getProductId()).map(p->p.getCode()).orElse(String.valueOf(l.getProductId())));
        m.put("license_key",l.getLicenseKey());m.put("licenseKey",l.getLicenseKey());
        m.put("previous_keys",l.getPreviousKeys()==null?"":l.getPreviousKeys());m.put("previousKeys",l.getPreviousKeys()==null?"":l.getPreviousKeys());
        m.put("owner_account_id",l.getOwnerUserId()==null?null:users.findById(l.getOwnerUserId()).map(User::getExternalId).orElse(String.valueOf(l.getOwnerUserId())));m.put("purchased_seats",l.getPurchasedSeats());m.put("seat_limit",l.getSeatLimit());
        m.put("max_hwid",l.getMaxHwid());m.put("expires_at",l.getExpiresAt()==null?null:l.getExpiresAt().toString());
        m.put("starts_at",l.getStartsAt()==null?null:l.getStartsAt().toString());m.put("created_at",l.getCreatedAt()==null?null:l.getCreatedAt().toString());
        m.put("updated_at",l.getUpdatedAt()==null?null:l.getUpdatedAt().toString());m.put("note",l.getNote());m.put("source",l.getSource());
        User owner = l.getOwnerUserId() == null ? null : users.findById(l.getOwnerUserId()).orElse(null);
        m.put("owner_email", owner == null ? null : owner.getEmail()); m.put("owner_phone", owner == null ? null : owner.getPhone());
        m.put("lifetime",l.getExpiresAt()==null);m.put("is_valid","active".equals(l.getStatus())&&(l.getExpiresAt()==null||l.getExpiresAt().isAfter(Instant.now())));
        m.put("remaining_seconds", l.getExpiresAt()==null?null:Math.max(0,java.time.Duration.between(Instant.now(),l.getExpiresAt()).getSeconds()));
        m.put("features", parseJsonValue(l.getFeaturesJson()));
        m.put("plan_snapshot",parseJsonValue(l.getPlanSnapshotJson()));m.put("policy_snapshot",parseJsonValue(l.getPolicySnapshotJson()));
        m.put("seat_used",countAssignedSeats(l));m.put("available_seats",Math.max(0,l.getSeatLimit()-countAssignedSeats(l)));
        return m;
    }
    private static Object parseJsonValue(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try { return new tools.jackson.databind.json.JsonMapper().readValue(raw, Object.class); }
        catch (Exception ignored) { return raw; }
    }
    private Long resolveUserId(String identifier) {
        if (identifier == null || identifier.isBlank()) throw new NotFoundException("user_not_found");
        try {
            Long numeric = Long.valueOf(identifier);
            if (users.existsById(numeric)) return numeric;
        } catch (NumberFormatException ignored) { }
        return users.findByExternalId(identifier).map(User::getUserId)
                .orElseThrow(() -> new NotFoundException("user_not_found"));
    }

    private License requireLicense(String identifier) {
        if (identifier == null || identifier.isBlank()) throw new NotFoundException("license_not_found");
        try {
            License byDatabaseId = licenses.findById(Long.valueOf(identifier)).orElse(null);
            if (byDatabaseId != null) return byDatabaseId;
        } catch (NumberFormatException ignored) { }
        return licenses.findByExternalId(identifier).orElseThrow(() -> new NotFoundException("license_not_found"));
    }

    private License requireLicenseForUpdate(String identifier) {
        License found = requireLicense(identifier);
        return licenses.findByIdForUpdate(found.getId()).orElseThrow(() -> new NotFoundException("license_not_found"));
    }

    private static String first(Map<String,Object> b,String... keys){for(String k:keys)if(b.get(k)!=null&&!String.valueOf(b.get(k)).isBlank())return String.valueOf(b.get(k)).trim();return null;}
    private static int integer(Map<String,Object>b,int d,String...keys){String x=first(b,keys);return x==null?d:Integer.parseInt(x);}
    private static boolean containsIgnoreCase(String v,String q){return v!=null&&v.toLowerCase().contains(q.toLowerCase());}
    private static String featuresJson(Object value){
        if(value==null)return "[]";
        if(value instanceof String s)return s.trim().startsWith("[")?s:"[\""+s.replace("\\","\\\\").replace("\"","\\\"")+"\"]";
        if(value instanceof List<?> list)return list.stream().map(v->"\""+String.valueOf(v).replace("\\","\\\\").replace("\"","\\\"")+"\"").collect(java.util.stream.Collectors.joining(",","[","]"));
        return "[]";
    }

    private Map<String, Object> activationResult(License license, LicenseDevice device) {
        Map<String, Object> m = licenseMap(license);
        // deviceName is optional in the activate contract; Map.of throws NPE on
        // null values, so absent names produced a HTTP 500 instead of a license.
        Map<String, Object> deviceInfo = new LinkedHashMap<>();
        deviceInfo.put("id", device.getId());
        deviceInfo.put("hwid", device.getHwid());
        deviceInfo.put("deviceName", device.getDeviceName() == null ? "" : device.getDeviceName());
        deviceInfo.put("status", device.getStatus());
        m.put("device", deviceInfo);
        return m;
    }

    private Map<String, Object> licenseMap(License license) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", license.getExternalId());
        m.put("database_id", license.getId());
        m.put("productId", products.findById(license.getProductId()).map(com.rayler.domain.product.Product::getCode).orElse(String.valueOf(license.getProductId())));
        m.put("planId", license.getPlanId());
        m.put("ownerUserId", license.getOwnerUserId());
        if (license.getLicenseKey() != null) {
            m.put("licenseKey", license.getLicenseKey());
        }
        m.put("keyPrefix", license.getKeyPrefix());
        m.put("purchasedSeats", license.getPurchasedSeats());
        m.put("features", license.getFeaturesJson());
        m.put("status", license.getStatus());
        m.put("maxHwid", license.getMaxHwid());
        m.put("seatLimit", license.getSeatLimit());
        m.put("expiresAt", license.getExpiresAt() == null ? null : license.getExpiresAt().toString());
        m.put("note", license.getNote());
        m.put("source", license.getSource());
        return m;
    }

    private java.util.Optional<License> findLicenseByKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) return java.util.Optional.empty();
        String identifier = rawKey.trim();
        java.util.Optional<License> found = licenses.findByLicenseKey(identifier)
                .or(() -> licenses.findByLicenseKeyHash(LicenseKeyCodec.hash(identifier)))
                .or(() -> licenses.findByExternalId(identifier));
        if (found.isPresent()) return found;
        try { return licenses.findById(Long.valueOf(identifier)); }
        catch (NumberFormatException ignored) { return java.util.Optional.empty(); }
    }


    // --- access helpers ---

    public License findByDatabaseId(Long licenseId) {
        return licenses.findById(licenseId).orElse(null);
    }

    public License requireAccessibleLicense(Long licenseId, Long userId) {
        License license = licenses.findById(licenseId)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertCanAccess(license, userId);
        return license;
    }

    public void assertCanAccess(License license, Long userId) {
        if (userId.equals(license.getOwnerUserId())) {
            return;
        }
        boolean member = members.existsByLicenseIdAndUserIdAndStatus(license.getId(), userId, "active");
        if (!member) {
            throw new ForbiddenException("license_access_denied");
        }
    }

    public void assertOwner(License license, Long userId) {
        if (!userId.equals(license.getOwnerUserId())) {
            // distinct key: owner_required belongs to the system-owner (god mode) check
            throw new ForbiddenException("license_owner_required");
        }
    }



    @Transactional
    public Map<String, Object> inviteMember(String licenseKey, String phoneOrUsername, Long ownerId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertOwner(license, ownerId);

        long assignedSeats = countAssignedSeats(license);
        if (assignedSeats + 1 > license.getSeatLimit()) {
            throw new LicenseException("seats_full");
        }

        var user = users.findByPhone(phoneOrUsername)
                .or(() -> users.findByUsername(phoneOrUsername))
                .or(() -> phoneOrUsername.contains("@") ? users.findByEmailIgnoreCase(phoneOrUsername) : java.util.Optional.<User>empty())
                .orElseThrow(() -> new NotFoundException("user_not_found"));

        if (user.getUserId().equals(license.getOwnerUserId())) {
            throw new LicenseException("cannot_invite_owner");
        }

        var existing = members.findByLicenseIdAndUserId(license.getId(), user.getUserId());
        if (existing.isPresent()) {
            LicenseMember m = existing.get();
            m.setStatus("active");
            m.setRole("member");
            members.save(m);
            return memberMap(m, user.getUsername(), user.getPhone());
        }

        LicenseMember created = members.save(LicenseMember.builder()
                .licenseId(license.getId())
                .userId(user.getUserId())
                .role("member")
                .status("active")
                .build());
        return memberMap(created, user.getUsername(), user.getPhone());
    }

    public List<Map<String, Object>> listMembers(String licenseKey, Long userId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertCanAccess(license, userId);

        return members.findByLicenseIdAndStatus(license.getId(), "active").stream()
                .map(m -> {
                    var u = users.findById(m.getUserId()).orElse(null);
                    return memberMap(m,
                            u == null ? null : u.getUsername(),
                            u == null ? null : u.getPhone());
                })
                .toList();
    }

    @Transactional
    public void removeMember(String licenseKey, Long memberUserId, Long ownerId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertOwner(license, ownerId);

        LicenseMember m = members.findByLicenseIdAndUserId(license.getId(), memberUserId)
                .orElseThrow(() -> new NotFoundException("member_not_found"));
        m.setStatus("removed");
        members.save(m);
        // Free any active runtime session the removed member still holds.
        activations.findByLicenseIdAndMemberUserIdAndStatusOrderByLastSeenAtDesc(
                license.getId(), memberUserId, "active").forEach(a -> {
                    a.setStatus("released"); a.setReleasedAt(Instant.now()); activations.save(a);
                });
    }



    public List<Map<String, Object>> listDevices(String licenseKey, Long userId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertCanAccess(license, userId);
        return devices.findByLicenseIdAndStatus(license.getId(), "active").stream()
                .map(this::deviceMap)
                .toList();
    }

    @Transactional
    public Map<String, Object> heartbeat(String licenseKey, String hwid, Long userId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new LicenseException("license_not_found"));
        assertCanAccess(license, userId);

        if (!"active".equals(license.getStatus())) {
            throw new LicenseException("license_not_active");
        }
        if (license.getExpiresAt() != null && license.getExpiresAt().isBefore(Instant.now())) {
            throw new LicenseException("license_expired");
        }

        LicenseDevice device = devices.findByLicenseIdAndHwid(license.getId(), hwid)
                .orElseThrow(() -> new LicenseException("device_not_bound"));
        if (!"active".equals(device.getStatus())) {
            throw new LicenseException("device_revoked");
        }

        device.setLastSeenAt(Instant.now());
        devices.save(device);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("valid", true);
        result.put("licenseStatus", license.getStatus());
        result.put("expiresAt", license.getExpiresAt() == null ? null : license.getExpiresAt().toString());
        result.put("device", deviceMap(device));
        return result;
    }

    @Transactional
    public void deactivateDevice(String licenseKey, Long deviceId, Long userId) {
        License license = findLicenseByKey(licenseKey)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        assertCanAccess(license, userId);
        assertOwner(license, userId);

        LicenseDevice device = devices.findById(deviceId)
                .orElseThrow(() -> new NotFoundException("device_not_found"));
        if (!device.getLicenseId().equals(license.getId())) {
            throw new NotFoundException("device_not_found");
        }
        device.setStatus("revoked");
        devices.save(device);
    }

    private Map<String, Object> memberMap(LicenseMember m, String username, String phone) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", m.getId());
        map.put("userId", m.getUserId());
        map.put("username", username);
        map.put("phone", phone);
        map.put("role", m.getRole());
        map.put("status", m.getStatus());
        return map;
    }

    private Map<String, Object> deviceMap(LicenseDevice d) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", d.getId());
        map.put("hwid", d.getHwid());
        map.put("deviceName", d.getDeviceName());
        map.put("status", d.getStatus());
        map.put("lastSeenAt", d.getLastSeenAt() == null ? null : d.getLastSeenAt().toString());
        map.put("boundAt", d.getBoundAt() == null ? null : d.getBoundAt().toString());
        return map;
    }
}
