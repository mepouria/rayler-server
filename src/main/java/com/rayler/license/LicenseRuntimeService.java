package com.rayler.license;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;
import com.rayler.domain.license.*;
import com.rayler.domain.product.Product;
import com.rayler.domain.product.ProductLiveSession;
import com.rayler.domain.product.ProductLiveSessionRepository;
import com.rayler.domain.product.ProductRepository;
import com.rayler.domain.product.Plan;
import com.rayler.domain.product.PlanRepository;
import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ForbiddenException;
import com.rayler.exception.ConflictException;
import com.rayler.exception.LicenseException;
import com.rayler.exception.NotFoundException;
import com.rayler.license.dto.*;
import com.rayler.license.token.LicenseJwtService;
import com.rayler.util.PhoneNormalizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Runtime license protocol used by the desktop launcher.
 * Public IDs are stable strings; database IDs remain internal implementation details.
 */
@Service
public class LicenseRuntimeService {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final int FINGERPRINT_VERSION = 1;
    private static final int PRODUCT_PRESENCE_WINDOW_SECONDS = 45;
    // trial features are admin-configured per product (trial_features_json);
    // an empty list means the trial grants every feature (full access)

    private final LicenseRepository licenses;
    private final com.rayler.gamification.ArenaService arena;
    private final ProductRepository products;
    private final PlanRepository plans;
    private final UserRepository users;
    private final LicenseMemberRepository members;
    private final DeviceFingerprintRepository devices;
    private final LicenseActivationRepository activations;
    private final ProductLiveSessionRepository liveSessions;
    private final TrialClaimRepository trialClaims;
    private final LicenseJwtService jwt;
    private final JsonMapper mapper;
    private final int trialHours;
    private final int trialPolicyVersion;
    private final int maxLicenseSeats;

    public LicenseRuntimeService(
            LicenseRepository licenses,
            ProductRepository products,
            PlanRepository plans,
            UserRepository users,
            LicenseMemberRepository members,
            DeviceFingerprintRepository devices,
            LicenseActivationRepository activations,
            ProductLiveSessionRepository liveSessions,
            TrialClaimRepository trialClaims,
            LicenseJwtService jwt,
            JsonMapper mapper,
            @Value("${rayler.license.trial.hours:24}") int trialHours,
            @Value("${rayler.license.trial.policy-version:1}") int trialPolicyVersion,
            @Value("${rayler.license.max-seats:10}") int maxLicenseSeats,
            com.rayler.gamification.ArenaService arena) {
        this.licenses = licenses;
        this.arena = arena;
        this.products = products;
        this.plans = plans;
        this.users = users;
        this.members = members;
        this.devices = devices;
        this.activations = activations;
        this.liveSessions = liveSessions;
        this.trialClaims = trialClaims;
        this.jwt = jwt;
        this.mapper = mapper;
        this.trialHours = Math.max(1, trialHours);
        this.trialPolicyVersion = Math.max(1, trialPolicyVersion);
        this.maxLicenseSeats = Math.max(1, maxLicenseSeats);
    }

    @Transactional
    public ActivateLicenseResponse activate(ActivateLicenseRequest request, Long userId) {
        User user = activeUser(userId);
        Product product = activeProduct(request.productId());
        String fingerprintHash = hashHwid(request.hwid());
        License license = licenses.findByLicenseKeyForUpdate(request.licenseKey().trim())
                .or(() -> licenses.findByKeyHashForUpdate(LicenseKeyCodec.hash(request.licenseKey())))
                .orElseThrow(() -> new LicenseException("invalid_key"));

        if (!Objects.equals(license.getProductId(), product.getId())) {
            throw new LicenseException("wrong_product");
        }
        assertLicenseActive(license);

        // A custom license without an owner is claimed by its first authenticated activation.
        if (license.getOwnerUserId() == null) {
            license.setOwnerUserId(userId);
        }
        boolean owner = Objects.equals(license.getOwnerUserId(), userId);
        if (!owner && !isActiveMember(license.getId(), userId)) {
            throw new LicenseException("membership_required");
        }

        DeviceFingerprint device = getOrCreateDevice(fingerprintHash);
        Instant now = Instant.now();
        Optional<LicenseActivation> activeOnDevice = activations
                .findFirstByLicenseIdAndDeviceIdAndStatusOrderByActivatedAtDesc(
                        license.getId(), device.getId(), "active");

        if (activeOnDevice.isPresent()) {
            LicenseActivation activation = activeOnDevice.get();
            if (activation.getMemberUserId() != null && !activation.getMemberUserId().equals(userId)) {
                throw new LicenseException("device_in_use_by_another_account");
            }
            activation.setMemberUserId(userId);
            updateClientMetadata(activation, request);
            activation.setLastSeenAt(now);
            device.setLastSeenAt(now);
            if (license.getStartsAt() == null) license.setStartsAt(now);
            String token = jwt.issue(license, product.getCode(), device, activation, user);
            return activationResponse(license, product, device, activation, token);
        }

        Optional<LicenseActivation> otherDevice = activations
                .findFirstByLicenseIdAndMemberUserIdAndStatusOrderByActivatedAtDesc(
                        license.getId(), userId, "active");
        if (otherDevice.isPresent() && !otherDevice.get().getDeviceId().equals(device.getId())) {
            throw new LicenseException("account_device_limit");
        }

        // Concurrency enforcement: a "5 user" license allows exactly 5 accounts
        // (owner included) to hold an active session at the same time. A sixth
        // account is rejected here so the launcher can show a clear error.
        long activeUsers = countActiveUsers(license);
        if (activeUsers >= Math.max(1, license.getSeatLimit())) {
            throw new LicenseException("seats_full");
        }
        // The license key only works on a limited number of devices (hwid cap).
        long activeDevices = countActiveDevices(license);
        if (activeDevices >= Math.max(1, license.getMaxHwid())) {
            throw new LicenseException("hwid_limit_reached");
        }

        LicenseActivation activation = activations
                .findFirstByLicenseIdAndDeviceIdOrderByActivatedAtDesc(license.getId(), device.getId())
                .orElseGet(() -> LicenseActivation.builder()
                        .licenseId(license.getId())
                        .deviceId(device.getId())
                        .build());
        activation.setMemberUserId(userId);
        activation.setStatus("active");
        activation.setReleasedAt(null);
        activation.setLastSeenAt(now);
        updateClientMetadata(activation, request);
        device.setLastSeenAt(now);
        if (license.getStartsAt() == null) license.setStartsAt(now);

        LicenseActivation savedActivation = activations.save(activation);
        String token = jwt.issue(license, product.getCode(), device, savedActivation, user);
        return activationResponse(license, product, device, savedActivation, token);
    }

    @Transactional
    public HeartbeatResponse heartbeat(LicenseTokenRequest request) {
        Map<String, Object> claims = jwt.verify(request.jwt(), false).orElse(null);
        if (claims == null) return HeartbeatResponse.invalid();
        TokenContext context = resolveContext(claims, request.hwid(), true);
        if (context == null || !isLicenseActiveNow(context.license())) return HeartbeatResponse.invalid();

        Instant now = Instant.now();
        context.activation().setLastSeenAt(now);
        context.device().setLastSeenAt(now);
        // Arena usage tracking: real product usage minutes feed the usage tasks
        // and rank-point milestones. Clamped to 5 minutes per heartbeat.
        try {
            Long owner = context.license().getOwnerUserId();
            if (owner != null) {
                arena.addUsageMinutes(owner, context.product().getCode(), 1);
            }
        } catch (RuntimeException ignored) {
            // Usage tracking must never break the license heartbeat.
        }
        String renewed = jwt.issue(context.license(), context.product().getCode(),
                context.device(), context.activation(), context.member());
        return new HeartbeatResponse(true, iso(context.license().getExpiresAt()),
                context.product().getCode(), parseFeatures(context.license().getFeaturesJson()), renewed);
    }

    /**
     * Product presence is deliberately separate from the license heartbeat:
     * it represents the actual running product process, not just an active
     * launcher/license activation. The dashboard considers a process online
     * while this timestamp is within three 15-second ping intervals.
     */
    @Transactional
    public Map<String, Object> presence(ProductPresenceRequest request) {
        Map<String, Object> claims = jwt.verify(request.jwt(), false).orElse(null);
        if (claims == null) throw new ForbiddenException("invalid_jwt");
        TokenContext context = resolveContext(claims, request.hwid(), true);
        if (context == null) throw new ForbiddenException("invalid_activation_or_device");
        if (!Objects.equals(context.product().getCode(), request.productId())) {
            throw new ForbiddenException("license_product_mismatch");
        }

        Instant now = Instant.now();
        ProductLiveSession session = liveSessions.findByActivationId(context.activation().getId())
                .orElseGet(ProductLiveSession::new);
        session.setActivationId(context.activation().getId());
        session.setProductId(context.product().getId());
        session.setUserId(context.member().getUserId());
        session.setDeviceId(context.device().getId());
        session.setClientVersion(request.clientVersion());
        session.setLastSeenAt(now);
        liveSessions.save(session);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("live", true);
        result.put("product_id", context.product().getCode());
        result.put("client_version", request.clientVersion());
        result.put("server_time", now.toString());
        result.put("expires_in_seconds", PRODUCT_PRESENCE_WINDOW_SECONDS);
        return result;
    }

    @Transactional
    public Map<String, Object> presenceOffline(ProductPresenceRequest request) {
        Map<String, Object> claims = jwt.verify(request.jwt(), false)
                .orElseThrow(() -> new ForbiddenException("invalid_jwt"));
        TokenContext context = resolveContext(claims, request.hwid(), false);
        if (context == null) throw new ForbiddenException("invalid_activation_or_device");
        if (!Objects.equals(context.product().getCode(), request.productId())) {
            throw new ForbiddenException("license_product_mismatch");
        }
        liveSessions.deleteByActivationId(context.activation().getId());
        return Map.of("ok", true, "live", false, "product_id", context.product().getCode());
    }

    @Transactional
    public Map<String, Object> deactivate(LicenseTokenRequest request) {
        Map<String, Object> claims = jwt.verify(request.jwt(), false)
                .orElseThrow(() -> new ForbiddenException("invalid_jwt"));
        TokenContext context = resolveContext(claims, request.hwid(), false);
        if (context == null) throw new ForbiddenException("invalid_activation_or_device");
        releaseActivation(context.activation());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("license_id", publicId(context.license().getExternalId(), context.license().getId()));
        result.put("device_id", publicId(context.device().getExternalId(), context.device().getId()));
        return result;
    }

    @Transactional
    public Map<String, Object> deactivateByPreview(
            DeactivateByPreviewRequest request, Long currentUserId, boolean isAdmin
    ) {
        activeUser(currentUserId);
        Map<String, Object> claims = jwt.verify(request.jwt(), false)
                .orElseThrow(() -> new ForbiddenException("invalid_jwt"));
        TokenContext context = resolveContext(claims, request.hwid(), false);
        if (context == null) throw new ForbiddenException("invalid_current_device");
        if (!isAdmin && !Objects.equals(context.license().getOwnerUserId(), currentUserId)) {
            throw new ForbiddenException("not_owner");
        }

        DeviceFingerprint targetDevice = findDeviceByPublicId(request.targetDeviceId())
                .orElseThrow(() -> new NotFoundException("activation_not_found"));
        Long targetDeviceId = targetDevice.getId();
        if (targetDeviceId.equals(context.device().getId())) {
            throw new LicenseException("use_deactivate_for_self");
        }
        LicenseActivation target = activations
                .findFirstByLicenseIdAndDeviceIdAndStatusOrderByActivatedAtDesc(
                        context.license().getId(), targetDeviceId, "active")
                .orElseThrow(() -> new NotFoundException("activation_not_found"));
        releaseActivation(target);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("released_device_id", publicId(targetDevice.getExternalId(), targetDeviceId));
        return result;
    }

    @Transactional(readOnly = true)
    public LicenseInfoResponse info(LicenseTokenRequest request) {
        Map<String, Object> claims = jwt.verify(request.jwt(), true)
                .orElseThrow(() -> new ForbiddenException("invalid_jwt"));
        TokenContext context = resolveContext(claims, request.hwid(), true);
        if (context == null) throw new ForbiddenException("invalid_license_or_device");

        License license = context.license();
        List<LicenseInfoResponse.SessionInfo> sessions = activations
                .findByLicenseIdAndStatusOrderByLastSeenAtDesc(license.getId(), "active")
                .stream()
                .map(item -> new LicenseInfoResponse.SessionInfo(
                        publicId(item.getExternalId(), item.getId()),
                        devices.findById(item.getDeviceId()).map(d -> publicId(d.getExternalId(), d.getId())).orElse(String.valueOf(item.getDeviceId())),
                        item.getDeviceId().equals(context.device().getId()), item.getMachineName(),
                        item.getOsVersion(), item.getClientVersion(), item.getStatus(),
                        item.getActivatedAt() == null ? null : item.getActivatedAt().toString(),
                        item.getLastSeenAt() == null ? null : item.getLastSeenAt().toString()))
                .toList();

        Map<String, Object> licenseInfo = new LinkedHashMap<>();
        licenseInfo.put("id", publicId(license.getExternalId(), license.getId()));
        licenseInfo.put("key_prefix", license.getKeyPrefix());
        licenseInfo.put("product_id", context.product().getCode());
        licenseInfo.put("plan_id", resolvePlanId(license));
        Plan plan = license.getPlanId() == null ? null : plans.findById(license.getPlanId()).orElse(null);
        licenseInfo.put("plan_key", plan == null ? null : plan.getPlanKey());
        licenseInfo.put("plan_name", plan == null ? null : plan.getDisplayName());
        licenseInfo.put("status", license.getStatus());
        licenseInfo.put("source", license.getSource());
        licenseInfo.put("purchased_seats", license.getPurchasedSeats());
        licenseInfo.put("seat_limit", license.getSeatLimit());
        licenseInfo.put("seat_used", countActiveSeats(license));
        licenseInfo.put("features", parseFeatures(license.getFeaturesJson()));
        licenseInfo.put("activated_at", iso(license.getStartsAt()));
        licenseInfo.put("expires_at", iso(license.getExpiresAt()));
        long daysLeft = license.getExpiresAt() == null ? Long.MAX_VALUE
                : Math.max(0, Duration.between(Instant.now(), license.getExpiresAt()).toDays());
        licenseInfo.put("days_remaining", daysLeft == Long.MAX_VALUE ? null : daysLeft);

        Map<String, Object> ownerInfo = null;
        if (license.getOwnerUserId() != null) {
            ownerInfo = users.findById(license.getOwnerUserId()).map(owner -> {
                Map<String, Object> value = new LinkedHashMap<>();
                value.put("email", owner.getEmail());
                value.put("phone", owner.getPhone());
                return value;
            }).orElse(null);
        }
        return new LicenseInfoResponse(licenseInfo, ownerInfo, sessions,
                publicId(context.device().getExternalId(), context.device().getId()));
    }

    @Transactional
    public TrialResponse startTrial(StartTrialRequest request, Long userId) {
        User user = activeUser(userId);
        Product product = activeProduct(request.productId());
        List<String> trialFeatures = parseFeatures(product.getTrialFeaturesJson());
        String fingerprintHash = hashHwid(request.hwid());
        DeviceFingerprint device = getOrCreateDevice(fingerprintHash);
        device = devices.findByIdForUpdate(device.getId()).orElse(device);

        if (trialClaims.findByProductIdAndDeviceIdAndPolicyVersion(
                product.getId(), device.getId(), trialPolicyVersion).isPresent()) {
            throw new LicenseException("trial_already_used");
        }

        Instant now = Instant.now();
        Instant expiresAt = now.plus(Duration.ofHours(trialHours));
        String rawKey = LicenseKeyCodec.generate("TR");
        License trialLicense = License.builder()
                .productId(product.getId())
                .ownerUserId(userId)
                .licenseKey(rawKey)
                .licenseKeyHash(LicenseKeyCodec.hash(rawKey))
                .keyPrefix("TR")
                .status("active")
                .source("trial")
                .startsAt(now)
                .expiresAt(expiresAt)
                .purchasedSeats(1)
                .seatLimit(1)
                .maxHwid(1)
                .featuresJson(toJson(trialFeatures))
                .policySnapshotJson(toJson(Map.of(
                        "trial_hours", trialHours,
                        "policy_version", trialPolicyVersion,
                        "max_seat_cap", 1)))
                .note("Automatically issued trial license.")
                .build();
        trialLicense = licenses.saveAndFlush(trialLicense);

        TrialClaim claim = TrialClaim.builder()
                .productId(product.getId())
                .deviceId(device.getId())
                .fingerprintVersion(device.getFingerprintVersion())
                .policyVersion(trialPolicyVersion)
                .licenseId(trialLicense.getId())
                .accountId(userId)
                .claimedAt(now)
                .expiresAt(expiresAt)
                .decisionReason("trial_started")
                .build();
        trialClaims.save(claim);

        LicenseActivation activation = LicenseActivation.builder()
                .licenseId(trialLicense.getId())
                .deviceId(device.getId())
                .memberUserId(userId)
                .status("active")
                .machineName(request.machineName())
                .osVersion(request.osVersion())
                .clientVersion(request.clientVersion())
                .activatedAt(now)
                .lastSeenAt(now)
                .build();
        activation = activations.save(activation);
        device.setLastSeenAt(now);

        String token = jwt.issue(trialLicense, product.getCode(), device, activation, user);
        return new TrialResponse(token, expiresAt.toString(), product.getCode(),
                trialFeatures, publicId(device.getExternalId(), device.getId()), trialHours);
    }

    @Transactional(readOnly = true)
    public TrialStatusResponse trialStatus(String productCode, String rawHwid) {
        Product product = products.findByCode(productCode)
                .filter(p -> "active".equals(p.getStatus()))
                .orElseThrow(() -> new NotFoundException("product_not_found"));
        String fingerprintHash = hashHwid(rawHwid);
        Optional<DeviceFingerprint> device = devices.findByFingerprintHash(fingerprintHash);
        if (device.isEmpty()) {
            return new TrialStatusResponse(true, null, product.getCode(), null, null);
        }
        Optional<TrialClaim> claim = trialClaims.findByProductIdAndDeviceIdAndPolicyVersion(
                product.getId(), device.get().getId(), trialPolicyVersion);
        if (claim.isEmpty()) {
            return new TrialStatusResponse(true, null, product.getCode(), null, null);
        }
        TrialClaim existing = claim.get();
        return new TrialStatusResponse(false, "trial_already_used", product.getCode(),
                iso(existing.getClaimedAt()), iso(existing.getExpiresAt()));
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> myLicenses(Long userId) {
        activeUser(userId);
        Map<Long, License> unique = new LinkedHashMap<>();
        licenses.findByOwnerUserIdOrderByCreatedAtDesc(userId)
                .forEach(license -> unique.put(license.getId(), license));
        members.findByUserIdAndStatus(userId, "active").forEach(member ->
                licenses.findById(member.getLicenseId()).ifPresent(license -> {
                    if (!Objects.equals(license.getOwnerUserId(), userId)) {
                        unique.putIfAbsent(license.getId(), license);
                    }
                }));

        return unique.values().stream()
                .sorted(Comparator.comparing(License::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(license -> {
                    Product product = products.findById(license.getProductId()).orElse(null);
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("id", publicId(license.getExternalId(), license.getId()));
                    item.put("key_prefix", license.getKeyPrefix());
                    item.put("product_id", product == null ? null : product.getCode());
                    item.put("status", license.getStatus());
                    item.put("role", Objects.equals(license.getOwnerUserId(), userId) ? "owner" : "member");
                    item.put("purchased_seats", license.getPurchasedSeats());
                    item.put("seat_limit", license.getSeatLimit());
                    item.put("seat_used", countActiveSeats(license));
                    item.put("available_seats", Math.max(0, license.getSeatLimit() - countActiveSeats(license)));
                    item.put("features", parseFeatures(license.getFeaturesJson()));
                    item.put("expires_at", iso(license.getExpiresAt()));
                    item.put("created_at", iso(license.getCreatedAt()));
                    item.put("is_valid", isLicenseActiveNow(license));
                    return item;
                }).toList();
    }

    @Transactional
    public Map<String, Object> setSeatLimit(
            String identifier, int newLimit, Long callerId, boolean isAdmin
    ) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, true);
        if (!isLicenseActiveNow(license)) throw new LicenseException("license_not_active");
        if (newLimit < 1) throw new LicenseException("seat_limit_must_be_at_least_1");
        if (newLimit > maxLicenseSeats) throw new LicenseException("maximum_allowed_seats_" + maxLicenseSeats);
        if (newLimit > license.getPurchasedSeats()) {
            throw new LicenseException("cannot_exceed_purchased_seats_" + license.getPurchasedSeats());
        }
        int assigned = countActiveSeats(license);
        if (newLimit < assigned) {
            throw new LicenseException("cannot_set_below_assigned_members_" + assigned);
        }
        license.setSeatLimit(newLimit);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.putAll(seatSummary(license));
        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listMembers(String identifier, Long callerId, boolean isAdmin) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, false);
        List<Map<String, Object>> result = new ArrayList<>();
        List<LicenseMember> activeMembers = members
                .findByLicenseIdAndStatusOrderByAcceptedAtAsc(license.getId(), "active");
        for (LicenseMember member : activeMembers) {
            if (Objects.equals(member.getUserId(), license.getOwnerUserId()) || "owner".equals(member.getRole())) continue;
            User account = users.findById(member.getUserId()).orElse(null);
            List<Map<String, Object>> memberDevices = new ArrayList<>();
            for (LicenseActivation activation : activations
                    .findByLicenseIdAndMemberUserIdAndStatusOrderByLastSeenAtDesc(
                            license.getId(), member.getUserId(), "active")) {
                memberDevices.add(activationSummary(activation));
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("account_id", users.findById(member.getUserId()).map(u -> publicId(u.getExternalId(), u.getUserId())).orElse(String.valueOf(member.getUserId())));
            item.put("email", account == null ? null : account.getEmail());
            item.put("phone", account == null ? null : account.getPhone());
            item.put("role", member.getRole());
            item.put("status", member.getStatus());
            item.put("accepted_at", iso(member.getAcceptedAt()));
            item.put("device_active", !memberDevices.isEmpty());
            Map<String, Object> first = memberDevices.isEmpty() ? null : memberDevices.get(0);
            item.put("device_id", first == null ? null : first.get("device_id"));
            item.put("machine_name", first == null ? null : first.get("machine_name"));
            item.put("last_seen_at", first == null ? null : first.get("last_seen_at"));
            item.put("devices", memberDevices);
            item.put("device_count", memberDevices.size());
            result.add(item);
        }

        User owner = license.getOwnerUserId() == null ? null : users.findById(license.getOwnerUserId()).orElse(null);
        Map<String, Object> ownerInfo = new LinkedHashMap<>();
        ownerInfo.put("account_id", license.getOwnerUserId() == null ? null : users.findById(license.getOwnerUserId()).map(u -> publicId(u.getExternalId(), u.getUserId())).orElse(String.valueOf(license.getOwnerUserId())));
        ownerInfo.put("email", owner == null ? null : owner.getEmail());
        ownerInfo.put("consumes_seat", license.getOwnerUserId() != null);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("license_id", publicId(license.getExternalId(), license.getId()));
        response.putAll(seatSummary(license));
        response.put("owner", ownerInfo);
        response.put("members", result);
        response.put("member_count", result.size());
        return response;
    }

    @Transactional
    public Map<String, Object> inviteMember(
            String identifier, String invitee, Long callerId, boolean isAdmin
    ) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, true);
        if (!isLicenseActiveNow(license)) throw new LicenseException("license_not_active");
        if (invitee == null || invitee.isBlank()) throw new IllegalArgumentException("invitee_identifier_required");
        User target = findInvitee(invitee.trim())
                .orElseThrow(() -> new NotFoundException("account_not_found"));
        if (!"active".equals(target.getStatus())) throw new ForbiddenException("target_account_not_active");
        if (Objects.equals(target.getUserId(), license.getOwnerUserId())) {
            throw new LicenseException("account_is_license_owner");
        }

        Optional<LicenseMember> existing = members.findByLicenseIdAndUserId(license.getId(), target.getUserId());
        if (existing.filter(member -> "active".equals(member.getStatus())).isPresent()) {
            throw new ConflictException("already_member");
        }
        if (countActiveSeats(license) >= license.getSeatLimit()) throw new LicenseException("seat_limit");

        Instant now = Instant.now();
        LicenseMember member = existing.orElseGet(() -> LicenseMember.builder()
                .licenseId(license.getId()).userId(target.getUserId()).build());
        member.setRole("member");
        member.setStatus("active");
        member.setInvitedByUserId(license.getOwnerUserId());
        member.setInvitedAt(now);
        member.setAcceptedAt(now);
        members.save(member);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("account_id", publicId(target.getExternalId(), target.getUserId()));
        response.put("email", target.getEmail());
        response.put("role", "member");
        response.putAll(seatSummary(license));
        return response;
    }

    @Transactional
    public Map<String, Object> removeMember(
            String identifier, String accountId, Long callerId, boolean isAdmin
    ) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, true);
        User targetUser = findUserByPublicId(accountId)
                .orElseThrow(() -> new NotFoundException("member_not_found"));
        Long targetId = targetUser.getUserId();
        if (Objects.equals(targetId, license.getOwnerUserId())) throw new LicenseException("cannot_remove_owner");
        LicenseMember member = members.findByLicenseIdAndUserId(license.getId(), targetId)
                .filter(item -> "active".equals(item.getStatus()) && !"owner".equals(item.getRole()))
                .orElseThrow(() -> new NotFoundException("member_not_found"));
        member.setStatus("removed");
        activations.findByLicenseIdAndMemberUserIdAndStatusOrderByLastSeenAtDesc(
                license.getId(), targetId, "active").forEach(this::releaseActivation);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("removed_account_id", publicId(targetUser.getExternalId(), targetId));
        response.putAll(seatSummary(license));
        return response;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> listDevices(String identifier, Long callerId, boolean isAdmin) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, false);
        List<Map<String, Object>> result = new ArrayList<>();
        for (LicenseActivation activation : activations
                .findByLicenseIdAndStatusOrderByLastSeenAtDesc(license.getId(), "active")) {
            User account = activation.getMemberUserId() == null ? null
                    : users.findById(activation.getMemberUserId()).orElse(null);
            boolean ownerDevice = Objects.equals(activation.getMemberUserId(), license.getOwnerUserId());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("activation_id", publicId(activation.getExternalId(), activation.getId()));
            item.put("device_id", devices.findById(activation.getDeviceId()).map(d -> publicId(d.getExternalId(), d.getId())).orElse(String.valueOf(activation.getDeviceId())));
            item.put("account_id", activation.getMemberUserId() == null ? null : users.findById(activation.getMemberUserId()).map(u -> publicId(u.getExternalId(), u.getUserId())).orElse(String.valueOf(activation.getMemberUserId())));
            item.put("account_email", account == null ? null : account.getEmail());
            item.put("account_phone", account == null ? null : account.getPhone());
            item.put("account_role", ownerDevice ? "owner" : "member");
            item.put("machine_name", activation.getMachineName());
            item.put("os_version", activation.getOsVersion());
            item.put("client_version", activation.getClientVersion());
            item.put("status", activation.getStatus());
            item.put("activated_at", iso(activation.getActivatedAt()));
            item.put("last_seen_at", iso(activation.getLastSeenAt()));
            item.put("is_owner_device", ownerDevice);
            result.add(item);
        }
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("license_id", publicId(license.getExternalId(), license.getId()));
        response.putAll(seatSummary(license));
        response.put("device_count", result.size());
        response.put("devices", result);
        return response;
    }

    @Transactional
    public Map<String, Object> deactivateDevice(
            String identifier, String deviceId, Long callerId, boolean isAdmin
    ) {
        License license = requireOwnerLicense(identifier, callerId, isAdmin, true);
        DeviceFingerprint targetDevice = findDeviceByPublicId(deviceId)
                .orElseThrow(() -> new NotFoundException("active_device_not_found"));
        Long targetDeviceId = targetDevice.getId();
        LicenseActivation activation = activations
                .findFirstByLicenseIdAndDeviceIdAndStatusOrderByActivatedAtDesc(
                        license.getId(), targetDeviceId, "active")
                .orElseThrow(() -> new NotFoundException("active_device_not_found"));
        Long accountId = activation.getMemberUserId();
        releaseActivation(activation);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("ok", true);
        response.put("deactivated_device_id", publicId(targetDevice.getExternalId(), targetDeviceId));
        response.put("account_id", accountId == null ? null : users.findById(accountId).map(u -> publicId(u.getExternalId(), u.getUserId())).orElse(String.valueOf(accountId)));
        response.putAll(seatSummary(license));
        return response;
    }

    private License requireOwnerLicense(String identifier, Long callerId, boolean isAdmin, boolean lock) {
        activeUser(callerId);
        License found = findLicenseByIdentifier(identifier)
                .orElseThrow(() -> new NotFoundException("license_not_found"));
        if (!isAdmin && !Objects.equals(found.getOwnerUserId(), callerId)) {
            throw new ForbiddenException("not_license_owner");
        }
        if (lock) {
            return licenses.findByIdForUpdate(found.getId())
                    .orElseThrow(() -> new NotFoundException("license_not_found"));
        }
        return found;
    }

    private Optional<License> findLicenseByIdentifier(String identifier) {
        if (identifier == null || identifier.isBlank()) return Optional.empty();
        Optional<License> byExternalId = licenses.findByExternalId(identifier.trim());
        if (byExternalId.isPresent()) return byExternalId;
        Long id = parseId(identifier);
        if (id != null) {
            Optional<License> byId = licenses.findById(id);
            if (byId.isPresent()) return byId;
        }
        Optional<License> byPlainKey = licenses.findByLicenseKey(identifier.trim());
        if (byPlainKey.isPresent()) return byPlainKey;
        Optional<License> byHash = licenses.findByLicenseKeyHash(LicenseKeyCodec.hash(identifier));
        return byHash;
    }

    private Object resolvePlanId(License license) {
        if (license.getPlanSnapshotJson() != null && !license.getPlanSnapshotJson().isBlank()) {
            try {
                Map<String, Object> snapshot = mapper.readValue(license.getPlanSnapshotJson(),
                        new TypeReference<Map<String, Object>>() { });
                Object snapshotPlanId = snapshot.get("plan_id");
                if (snapshotPlanId != null) return snapshotPlanId;
            } catch (Exception ignored) {
                // Fall back to the normalized relational reference below.
            }
        }
        return license.getPlanId() == null ? null : String.valueOf(license.getPlanId());
    }

    private Map<String, Object> seatSummary(License license) {
        int used = countActiveSeats(license);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("seat_limit", license.getSeatLimit());
        summary.put("purchased_seats", license.getPurchasedSeats());
        summary.put("seat_used", used);
        summary.put("available_seats", Math.max(0, license.getSeatLimit() - used));
        return summary;
    }

    private Map<String, Object> activationSummary(LicenseActivation activation) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("activation_id", publicId(activation.getExternalId(), activation.getId()));
        item.put("device_id", devices.findById(activation.getDeviceId()).map(d -> publicId(d.getExternalId(), d.getId())).orElse(String.valueOf(activation.getDeviceId())));
        item.put("machine_name", activation.getMachineName());
        item.put("os_version", activation.getOsVersion());
        item.put("client_version", activation.getClientVersion());
        item.put("activated_at", iso(activation.getActivatedAt()));
        item.put("last_seen_at", iso(activation.getLastSeenAt()));
        item.put("status", activation.getStatus());
        return item;
    }

    private ActivateLicenseResponse activationResponse(
            License license, Product product, DeviceFingerprint device,
            LicenseActivation activation, String token
    ) {
        return new ActivateLicenseResponse(token, iso(license.getExpiresAt()), product.getCode(),
                parseFeatures(license.getFeaturesJson()), publicId(device.getExternalId(), device.getId()),
                countActiveSeats(license), license.getSeatLimit());
    }

    private TokenContext resolveContext(Map<String, Object> claims, String rawHwid, boolean requireValidLicense) {
        String licensePublicId = stringClaim(claims, "lic");
        String devicePublicId = stringClaim(claims, "dev");
        String activationPublicId = stringClaim(claims, "act");
        if (isBlank(licensePublicId) || isBlank(devicePublicId) || isBlank(activationPublicId)) return null;

        License license = findLicenseByPublicId(licensePublicId).orElse(null);
        if (license == null || (requireValidLicense && !isLicenseActiveNow(license))) return null;
        Product product = products.findById(license.getProductId()).orElse(null);
        if (product == null || !Objects.equals(product.getCode(), stringClaim(claims, "product"))) return null;

        String expectedOwnerId = license.getOwnerUserId() == null ? ""
                : users.findById(license.getOwnerUserId())
                    .map(owner -> publicId(owner.getExternalId(), owner.getUserId()))
                    .orElse(String.valueOf(license.getOwnerUserId()));
        if (!Objects.equals(stringClaim(claims, "owner"), expectedOwnerId)) return null;

        DeviceFingerprint device = findDeviceByPublicId(devicePublicId).orElse(null);
        if (device == null) return null;
        String suppliedHash;
        try {
            suppliedHash = hashHwid(rawHwid);
        } catch (LicenseException ex) {
            return null;
        }
        if (!constantTimeEquals(device.getFingerprintHash(), suppliedHash)
                || !constantTimeEquals(device.getFingerprintHash(), stringClaim(claims, "fp"))) return null;

        LicenseActivation activation = findActivationByPublicId(activationPublicId, license.getId()).orElse(null);
        if (activation == null || !Objects.equals(activation.getDeviceId(), device.getId())
                || !"active".equals(activation.getStatus())) return null;
        Long memberId = activation.getMemberUserId();
        if (memberId == null) return null;
        User member = users.findById(memberId).filter(u -> "active".equals(u.getStatus())).orElse(null);
        if (member == null) return null;
        String expectedMemberId = publicId(member.getExternalId(), member.getUserId());
        if (!Objects.equals(expectedMemberId, stringClaim(claims, "member"))
                || !Objects.equals(expectedMemberId, stringClaim(claims, "sub"))) return null;
        if (!isActiveMemberOrOwner(license, memberId)) return null;
        return new TokenContext(license, product, device, activation, member);
    }

    private Optional<License> findLicenseByPublicId(String publicId) {
        Optional<License> byExternal = licenses.findByExternalId(publicId);
        if (byExternal.isPresent()) return byExternal;
        Long internalId = parseId(publicId);
        return internalId == null ? Optional.empty() : licenses.findById(internalId);
    }

    private Optional<DeviceFingerprint> findDeviceByPublicId(String publicId) {
        Optional<DeviceFingerprint> byExternal = devices.findByExternalId(publicId);
        if (byExternal.isPresent()) return byExternal;
        Long internalId = parseId(publicId);
        return internalId == null ? Optional.empty() : devices.findById(internalId);
    }

    private Optional<LicenseActivation> findActivationByPublicId(String publicId, Long licenseId) {
        Optional<LicenseActivation> byExternal = activations.findByExternalIdAndLicenseId(publicId, licenseId);
        if (byExternal.isPresent()) return byExternal;
        Long internalId = parseId(publicId);
        return internalId == null ? Optional.empty() : activations.findByIdAndLicenseId(internalId, licenseId);
    }

    private Optional<User> findUserByPublicId(String publicId) {
        if (publicId == null || publicId.isBlank()) return Optional.empty();
        Optional<User> byExternal = users.findByExternalId(publicId);
        if (byExternal.isPresent()) return byExternal;
        Long internalId = parseId(publicId);
        return internalId == null ? Optional.empty() : users.findById(internalId);
    }

    private static String publicId(String externalId, Long internalId) {
        return externalId == null || externalId.isBlank() ? String.valueOf(internalId) : externalId;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private boolean isLicenseActiveNow(License license) {
        return "active".equals(license.getStatus())
                && (license.getExpiresAt() == null || license.getExpiresAt().isAfter(Instant.now()));
    }

    private void assertLicenseActive(License license) {
        if ("revoked".equals(license.getStatus())) throw new LicenseException("revoked");
        if ("suspended".equals(license.getStatus())) throw new LicenseException("suspended");
        if (!isLicenseActiveNow(license)) throw new LicenseException("expired");
    }

    private boolean isActiveMemberOrOwner(License license, Long userId) {
        return Objects.equals(license.getOwnerUserId(), userId) || isActiveMember(license.getId(), userId);
    }

    private boolean isActiveMember(Long licenseId, Long userId) {
        return members.findByLicenseIdAndUserId(licenseId, userId)
                .filter(m -> "active".equals(m.getStatus()) && !"owner".equals(m.getRole()))
                .isPresent();
    }

    private int countActiveSeats(License license) {
        int ownerCount = license.getOwnerUserId() == null ? 0 : 1;
        int memberCount = (int) members.findByLicenseIdAndStatus(license.getId(), "active").stream()
                .filter(m -> !Objects.equals(m.getUserId(), license.getOwnerUserId()))
                .filter(m -> !"owner".equals(m.getRole()))
                .count();
        return ownerCount + memberCount;
    }

    /** Distinct accounts that currently hold an active session (concurrent usage). */
    private long countActiveUsers(License license) {
        return activations.findByLicenseIdAndStatusOrderByLastSeenAtDesc(license.getId(), "active").stream()
                .map(LicenseActivation::getMemberUserId)
                .filter(Objects::nonNull)
                .distinct()
                .count();
    }

    /** Distinct devices that currently hold an active session (hwid cap). */
    private long countActiveDevices(License license) {
        return activations.findByLicenseIdAndStatusOrderByLastSeenAtDesc(license.getId(), "active").stream()
                .map(LicenseActivation::getDeviceId)
                .filter(Objects::nonNull)
                .distinct()
                .count();
    }

    /** Invites are resolved against username, phone or email (in that order). */
    private Optional<User> findInvitee(String value) {
        Optional<User> byUsername = users.findByUsername(value);
        if (byUsername.isPresent()) return byUsername;
        if (value.contains("@")) {
            return users.findByEmailIgnoreCase(value);
        }
        return users.findByPhone(PhoneNormalizer.normalize(value));
    }

    private DeviceFingerprint getOrCreateDevice(String hash) {
        Optional<DeviceFingerprint> existing = devices.findByFingerprintHash(hash);
        if (existing.isPresent()) {
            DeviceFingerprint device = existing.get();
            device.setLastSeenAt(Instant.now());
            return device;
        }
        DeviceFingerprint device = DeviceFingerprint.builder()
                .fingerprintHash(hash)
                .fingerprintVersion(FINGERPRINT_VERSION)
                .riskScore(0)
                .firstSeenAt(Instant.now())
                .lastSeenAt(Instant.now())
                .build();
        return devices.saveAndFlush(device);
    }

    private User activeUser(Long userId) {
        return users.findById(userId)
                .filter(user -> "active".equals(user.getStatus()))
                .orElseThrow(() -> new ForbiddenException("account_unavailable"));
    }

    private Product activeProduct(String code) {
        return products.findByCode(code)
                .filter(product -> "active".equals(product.getStatus()))
                .orElseThrow(() -> new NotFoundException("product_not_found"));
    }

    private void releaseActivation(LicenseActivation activation) {
        liveSessions.deleteByActivationId(activation.getId());
        activation.setStatus("released");
        activation.setReleasedAt(Instant.now());
    }

    private void updateClientMetadata(LicenseActivation activation, ActivateLicenseRequest request) {
        if (request.machineName() != null && !request.machineName().isBlank()) activation.setMachineName(request.machineName());
        if (request.osVersion() != null && !request.osVersion().isBlank()) activation.setOsVersion(request.osVersion());
        if (request.clientVersion() != null && !request.clientVersion().isBlank()) activation.setClientVersion(request.clientVersion());
    }

    private String hashHwid(String raw) {
        if (raw == null) throw new LicenseException("invalid_hwid");
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() < 16 || normalized.length() > 128) throw new LicenseException("invalid_hwid");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(normalized.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    private boolean constantTimeEquals(String left, String right) {
        if (left == null || right == null) return false;
        return MessageDigest.isEqual(left.getBytes(StandardCharsets.US_ASCII), right.getBytes(StandardCharsets.US_ASCII));
    }

    private List<String> parseFeatures(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        try {
            return mapper.readValue(raw, STRING_LIST).stream()
                    .filter(Objects::nonNull).map(String::trim).filter(s -> !s.isEmpty()).distinct().toList();
        } catch (Exception ignored) {
            return List.of();
        }
    }

    private String toJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception ex) {
            throw new IllegalStateException("json_serialization_failed", ex);
        }
    }

    private static Long parseId(Object value) {
        if (value == null) return null;
        try { return Long.parseLong(value.toString()); }
        catch (NumberFormatException ignored) { return null; }
    }

    private static String stringClaim(Map<String, Object> claims, String key) {
        Object value = claims.get(key);
        return value == null ? null : value.toString();
    }

    private static String iso(Instant value) {
        return value == null ? null : value.toString();
    }

    private record TokenContext(
            License license, Product product, DeviceFingerprint device,
            LicenseActivation activation, User member
    ) { }
}
