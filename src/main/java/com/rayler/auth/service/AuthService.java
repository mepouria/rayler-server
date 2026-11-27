package com.rayler.auth.service;

import com.rayler.auth.dto.request.PasswordRecoveryRequest;
import com.rayler.auth.dto.response.AuthResponseDto;
import com.rayler.domain.user.User;
import com.rayler.domain.auth.RefreshToken;
import com.rayler.domain.auth.RefreshTokenRepository;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.*;
import com.rayler.otp.EmailSender;
import com.rayler.otp.Otp;
import com.rayler.security.authentication.request.OtpRegisterRequest;
import com.rayler.security.password.PasswordHasher;
import com.rayler.util.MessageUtil;
import com.rayler.util.PhoneNormalizer;
import ir.mira.cache.Cache;
import ir.mira.security.authentication.Authentication;
import ir.mira.security.authentication.AuthenticationManager;
import ir.mira.security.session.SecuritySessionManager;
import ir.mira.security.session.Session;
import ir.mira.security.session.SessionClient;
import ir.mira.security.session.SessionId;
import ir.mira.security.token.jwt.JwtAuthenticationContext;
import ir.mira.security.token.jwt.JwtAuthenticationManager;
import ir.mira.token.jwt.JwtToken;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.List;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Duration OTP_TTL = Duration.ofMinutes(2);
    private static final Duration VERIFY_TTL = Duration.ofMinutes(10);
    private static final Duration CHALLENGE_TTL = Duration.ofMinutes(5);
    private static final int MAX_ATTEMPTS = 5;
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final AuthenticationManager authenticationManager;
    private final JwtAuthenticationManager jwt;
    private final SecuritySessionManager sessions;
    private final Otp otp;
    private final EmailSender emailSender;
    private final PasswordHasher passwordHasher;
    private final UserRepository userRepository;
    private final Cache cache;
    private final RefreshTokenRepository refreshTokens;
    private final MessageUtil messages;
    private final com.rayler.gamification.ArenaService arena;
    @Value("${rayler.security.admin-emails:}") private String adminEmails;
    /** Exactly one account becomes the owner (god mode) when it registers with this email. */
    @Value("${rayler.security.owner-email:}") private String ownerEmail;
    @Value("${rayler.otp.expose-debug-code:false}") private boolean exposeDebugCode;
    private final SecureRandom random = new SecureRandom();

    public AuthService(
            Cache cache,
            AuthenticationManager authenticationManager,
            JwtAuthenticationManager jwt,
            SecuritySessionManager sessions,
            Otp otp,
            EmailSender emailSender,
            PasswordHasher passwordHasher,
            UserRepository userRepository,
            RefreshTokenRepository refreshTokens,
            MessageUtil messages,
            com.rayler.gamification.ArenaService arena
    ) {
        this.arena = arena;
        this.authenticationManager = authenticationManager;
        this.jwt = jwt;
        this.sessions = sessions;
        this.otp = otp;
        this.emailSender = emailSender;
        this.passwordHasher = passwordHasher;
        this.userRepository = userRepository;
        this.cache = cache;
        this.refreshTokens = refreshTokens;
        this.messages = messages;
    }

    public Map<String, Object> sendVerificationCode(String phone, String purpose) {
        phone = PhoneNormalizer.normalize(phone);

        if ("register".equals(purpose) && userRepository.existsByPhone(phone)) {
            throw new ConflictException("account_already_exists");
        }
        if ("resetPassword".equals(purpose) && !userRepository.existsByPhone(phone)) {
            // anti-enumeration: same shape response, no SMS
            return Map.of("ok", true, "cooldownSeconds", OTP_TTL.toSeconds());
        }

        String cooldownKey = "otp:cd:" + purpose + ":" + phone;
        if (cache.get(cooldownKey, String.class).isPresent()) {
            throw new CooldownOtpException("otp_cooldown");
        }

        String code = generateOtp();
        String otpKey = "otp:" + purpose + ":" + phone;
        String text = "register".equals(purpose)
                ? "Rayler\n\nکد تایید ثبت نام: " + code + "\n\nاین کد را در اختیار کسی قرار ندهید!"
                : "ownerTransfer".equals(purpose)
                    ? "Rayler\n\nکد تایید انتقال مالکیت: " + code + "\n\nاگر این درخواست را ثبت نکرده‌اید، کد را نادیده بگیرید."
                    : "Rayler\n\nکد تایید بازیابی رمز عبور: " + code + "\n\nاین کد را در اختیار کسی قرار ندهید!";

        // Do not create an OTP/cooldown when the SMS provider rejects the send.
        otp.send(phone, text);
        cache.put(otpKey, Map.of(
                "hash", sha256(code),
                "attempts", 0
        ), OTP_TTL);
        cache.put(cooldownKey, "1", OTP_TTL);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("cooldownSeconds", OTP_TTL.toSeconds());
        if (exposeDebugCode) body.put("debugOtp", code);
        return body;
    }

    public Map<String, Object> validateOtp(String phone, String purpose, String code) {
        phone = PhoneNormalizer.normalize(phone);
        String otpKey = "otp:" + purpose + ":" + phone;

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get(otpKey, Map.class)
                .orElseThrow(() -> new InvalidOtpException("invalid_otp"));

        int attempts = ((Number) payload.getOrDefault("attempts", 0)).intValue();
        if (attempts >= MAX_ATTEMPTS) {
            cache.evict(otpKey);
            throw new InvalidOtpException("otp_attempts_exceeded");
        }

        String expected = String.valueOf(payload.get("hash"));
        if (!constantTimeEquals(expected, sha256(code == null ? "" : code.trim()))) {
            cache.put(otpKey, Map.of("hash", expected, "attempts", attempts + 1), OTP_TTL);
            throw new InvalidOtpException("invalid_otp");
        }

        cache.evict(otpKey);
        cache.evict("otp:cd:" + purpose + ":" + phone);

        String token = randomToken();
        String verifyKey = "verify:" + purpose + ":" + token;
        cache.put(verifyKey, Map.of("phone", phone, "purpose", purpose), VERIFY_TTL);

        return Map.of(
                "ok", true,
                "verificationToken", token,
                "purpose", purpose,
                "expiresInSeconds", VERIFY_TTL.toSeconds()
        );
    }

    // ------------------------------------------------------------------
    // Login with username or phone (+ optional email for legacy clients)
    // ------------------------------------------------------------------

    /**
     * Step 1 of login. The identifier is matched against username first, then phone.
     * Email logins are intentionally rejected with a helpful Persian message.
     * When two-factor authentication is enabled a challenge token is returned instead
     * of tokens; the client must complete POST /v1/auth/login/2fa.
     */
    @Transactional
    public Object loginByIdentifier(String identifier, String phone, String password, SessionClient client) {
        String raw = identifier != null && !identifier.isBlank() ? identifier.trim() : phone;
        if (raw != null && raw.contains("@")) {
            throw new InvalidCredentialsException("email_login_disabled");
        }
        if (raw == null || raw.isBlank()) {
            throw new InvalidCredentialsException("identifier-required");
        }

        User user = findLoginUser(raw);
        if ("banned".equals(user.getStatus())) {
            throw new AccountBannedException(banMessage(user));
        }
        if (!"active".equals(user.getStatus()) || password == null || !passwordHasher.matches(password, user.getPasswordHash())) {
            throw new InvalidCredentialsException("invalid_credentials");
        }

        String channel = user.getTwoFactorChannel();
        if (channel != null && !"none".equals(channel)) {
            String code = generateOtp();
            String challenge = randomToken();
            sendTwoFactorCode(user, channel, code);
            cache.put("2fa:challenge:" + challenge, Map.of(
                    "userId", user.getUserId(),
                    "hash", sha256(code),
                    "attempts", 0
            ), CHALLENGE_TTL);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("two_factor_required", true);
            body.put("twoFactorRequired", true);
            body.put("challenge_token", challenge);
            body.put("channel", channel);
            body.put("expiresInSeconds", CHALLENGE_TTL.toSeconds());
            if (exposeDebugCode) body.put("debugOtp", code);
            return body;
        }

        return issueTokens(new Authentication(new com.rayler.security.authentication.RaylerPrincipal(user.getUserId())), client);
    }

    /** Builds the localized ban message including reason and (if temporary) the expiry date. */
    private String banMessage(User user) {
        String reason = user.getBanReason() == null || user.getBanReason().isBlank() ? null : user.getBanReason().trim();
        java.time.Instant until = user.getBannedUntil();
        if (until != null) {
            String date = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault()).format(until);
            return reason != null ? messages.format("account_banned_until_reason", date, reason) : messages.format("account_banned_until", date);
        }
        return reason != null ? messages.format("account_banned_reason", reason) : messages.get("account_banned");
    }

    /** Step 2 of two-factor login: verify the OTP bound to the challenge token. */
    @Transactional
    public AuthResponseDto loginTwoFactor(String challengeToken, String code, SessionClient client) {
        if (challengeToken == null || challengeToken.isBlank()) {
            throw new InvalidCredentialsException("two_factor_challenge_expired");
        }
        String key = "2fa:challenge:" + challengeToken;
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get(key, Map.class)
                .orElseThrow(() -> new InvalidCredentialsException("two_factor_challenge_expired"));

        int attempts = ((Number) payload.getOrDefault("attempts", 0)).intValue();
        if (attempts >= MAX_ATTEMPTS) {
            cache.evict(key);
            throw new InvalidOtpException("two_factor_code_invalid");
        }
        String expected = String.valueOf(payload.get("hash"));
        if (!constantTimeEquals(expected, sha256(code == null ? "" : code.trim()))) {
            cache.put(key, Map.of("userId", payload.get("userId"), "hash", expected, "attempts", attempts + 1), CHALLENGE_TTL);
            throw new InvalidOtpException("two_factor_code_invalid");
        }
        cache.evict(key);
        Long userId = ((Number) payload.get("userId")).longValue();
        User user = userRepository.findById(userId)
                .filter(u -> "active".equals(u.getStatus()))
                .orElseThrow(() -> new InvalidCredentialsException("account_not_active"));
        return issueTokens(new Authentication(new com.rayler.security.authentication.RaylerPrincipal(userId)), client);
    }

    private User findLoginUser(String identifier) {
        String value = identifier.trim();
        if (value.matches("09\\d{9}")) {
            return userRepository.findByPhone(PhoneNormalizer.normalize(value))
                    .or(() -> userRepository.findByUsername(value))
                    .orElseThrow(() -> new InvalidCredentialsException("invalid_credentials"));
        }
        return userRepository.findByUsername(value)
                .or(() -> userRepository.findByPhone(PhoneNormalizer.normalize(value)))
                .orElseThrow(() -> new InvalidCredentialsException("invalid_credentials"));
    }

    private void sendTwoFactorCode(User user, String channel, String code) {
        String text = "Rayler\n\nکد ورود دو مرحله‌ای: " + code + "\n\nاین کد را در اختیار کسی قرار ندهید!";
        if ("email".equals(channel)) {
            if (user.getEmail() == null || user.getEmailVerifiedAt() == null) {
                throw new ForbiddenException("two_factor_email_not_verified");
            }
            emailSender.send(user.getEmail(), "Rayler - کد ورود دو مرحله‌ای", text);
            return;
        }
        if (user.getPhone() == null || user.getPhoneVerifiedAt() == null) {
            throw new ForbiddenException("two_factor_phone_not_verified");
        }
        otp.send(user.getPhone(), text);
    }

    // ------------------------------------------------------------------
    // Two-factor settings
    // ------------------------------------------------------------------

    @Transactional
    public Map<String, Object> enableTwoFactor(Long userId, String channel, String password) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        if (!passwordHasher.matches(password == null ? "" : password, user.getPasswordHash())) {
            throw new InvalidCredentialsException("current_password_wrong");
        }
        if (!"email".equals(channel) && !"phone".equals(channel)) {
            throw new IllegalArgumentException("two_factor_channel_invalid");
        }
        if ("email".equals(channel) && (user.getEmail() == null || user.getEmailVerifiedAt() == null)) {
            throw new ForbiddenException("two_factor_email_not_verified");
        }
        if ("phone".equals(channel) && (user.getPhone() == null || user.getPhoneVerifiedAt() == null)) {
            throw new ForbiddenException("two_factor_phone_not_verified");
        }
        user.setTwoFactorChannel(channel);
        userRepository.save(user);
        return userMap(user);
    }

    @Transactional
    public Map<String, Object> disableTwoFactor(Long userId, String password) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        if (!passwordHasher.matches(password == null ? "" : password, user.getPasswordHash())) {
            throw new InvalidCredentialsException("current_password_wrong");
        }
        user.setTwoFactorChannel("none");
        userRepository.save(user);
        return userMap(user);
    }

    // ------------------------------------------------------------------
    // Email add / verify (profile)
    // ------------------------------------------------------------------

    /** Sends a verification code to the new email address of the current user. */
    public Map<String, Object> sendEmailChangeCode(Long userId, String rawEmail) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        String email = rawEmail == null ? null : rawEmail.trim().toLowerCase();
        if (email == null || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("invalid_email");
        }
        userRepository.findByEmailIgnoreCase(email)
                .filter(existing -> !existing.getUserId().equals(userId))
                .ifPresent(existing -> { throw new ConflictException("email_already_registered"); });

        String cooldownKey = "otp:cd:emailChange:" + userId;
        if (cache.get(cooldownKey, String.class).isPresent()) {
            throw new CooldownOtpException("otp_cooldown");
        }
        String code = generateOtp();
        emailSender.send(email, "Rayler - کد تأیید ایمیل",
                "Rayler\n\nکد تأیید ایمیل شما: " + code + "\n\nاین کد را در اختیار کسی قرار ندهید!");
        cache.put("otp:emailChange:" + userId, Map.of(
                "hash", sha256(code),
                "email", email,
                "attempts", 0
        ), OTP_TTL);
        cache.put(cooldownKey, "1", OTP_TTL);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("ok", true);
        body.put("cooldownSeconds", OTP_TTL.toSeconds());
        if (exposeDebugCode) body.put("debugOtp", code);
        return body;
    }

    /** Confirms the pending email change with the OTP code. */
    @Transactional
    public Map<String, Object> confirmEmailChange(Long userId, String code) {
        String key = "otp:emailChange:" + userId;
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get(key, Map.class)
                .orElseThrow(() -> new IllegalArgumentException("email_change_code_invalid"));

        int attempts = ((Number) payload.getOrDefault("attempts", 0)).intValue();
        if (attempts >= MAX_ATTEMPTS) {
            cache.evict(key);
            throw new IllegalArgumentException("email_change_code_invalid");
        }
        String expected = String.valueOf(payload.get("hash"));
        if (!constantTimeEquals(expected, sha256(code == null ? "" : code.trim()))) {
            cache.put(key, Map.of("hash", expected, "email", payload.get("email"), "attempts", attempts + 1), OTP_TTL);
            throw new IllegalArgumentException("email_change_code_invalid");
        }
        cache.evict(key);
        cache.evict("otp:cd:emailChange:" + userId);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        String email = String.valueOf(payload.get("email"));
        userRepository.findByEmailIgnoreCase(email)
                .filter(existing -> !existing.getUserId().equals(userId))
                .ifPresent(existing -> { throw new ConflictException("email_already_registered"); });
        user.setEmail(email);
        user.setEmailVerifiedAt(Instant.now());
        userRepository.save(user);
        return userMap(user);
    }

    public AuthResponseDto register(OtpRegisterRequest request, SessionClient client) {
        Authentication authentication = authenticationManager.authenticate(request);
        return issueTokens(authentication, client);
    }

    @Transactional
    public AuthResponseDto registerDirect(String email, String phone, String password, SessionClient client) {
        String normalizedEmail = email == null || email.isBlank() ? null : email.trim().toLowerCase();
        String normalizedPhone = phone == null || phone.isBlank() ? null : PhoneNormalizer.normalize(phone);
        if (normalizedEmail == null && normalizedPhone == null) throw new RegistrationFailedException("email_or_phone_required");
        if (normalizedEmail != null && !EMAIL_PATTERN.matcher(normalizedEmail).matches()) throw new RegistrationFailedException("invalid_email");
        if (normalizedPhone != null && !normalizedPhone.matches("^[0-9+ -]{8,32}$")) throw new RegistrationFailedException("invalid_phone");
        if (password == null || password.length() < 8 || password.length() > 128) throw new RegistrationFailedException("password_too_short");
        if (normalizedEmail != null && userRepository.existsByEmailIgnoreCase(normalizedEmail)) throw new ConflictException("email_already_registered");
        if (normalizedPhone != null && userRepository.existsByPhone(normalizedPhone)) throw new ConflictException("phone_already_registered");
        boolean admin = normalizedEmail != null && java.util.Arrays.stream(adminEmails.split(","))
                .map(String::trim).filter(v -> !v.isEmpty()).anyMatch(normalizedEmail::equalsIgnoreCase);
        boolean owner = normalizedEmail != null && !normalizedEmail.isBlank()
                && ownerEmail != null && !ownerEmail.isBlank()
                && ownerEmail.trim().equalsIgnoreCase(normalizedEmail)
                && !userRepository.existsByOwnerTrue();
        User user = userRepository.save(User.builder().email(normalizedEmail).phone(normalizedPhone)
                .passwordHash(passwordHasher.hash(password)).status("active")
                .admin(admin || owner).superAdmin(owner).owner(owner).build());
        return issueTokens(new Authentication(new com.rayler.security.authentication.RaylerPrincipal(user.getUserId())), client);
    }

    @Transactional
    public AuthResponseDto refresh(String rawToken, SessionClient client) {
        if (rawToken == null || rawToken.isBlank()) throw new InvalidCredentialsException("invalid_refresh_token");
        RefreshToken old = refreshTokens.findByTokenHash(sha256(rawToken)).orElseThrow(() -> new InvalidCredentialsException("invalid_refresh_token"));
        if (old.getRevokedAt() != null) throw new InvalidCredentialsException("session_revoked");
        if (old.getExpiresAt().isBefore(Instant.now())) throw new InvalidCredentialsException("session_expired");
        old.setRevokedAt(Instant.now()); refreshTokens.save(old);
        User user = userRepository.findById(old.getUserId()).filter(u -> "active".equals(u.getStatus()))
                .orElseThrow(() -> new InvalidCredentialsException("account_not_active"));
        return issueTokens(new Authentication(new com.rayler.security.authentication.RaylerPrincipal(user.getUserId())), client);
    }

    @Transactional
    public void revokeRefreshToken(Long userId, String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return;
        refreshTokens.findByTokenHash(sha256(rawToken)).filter(t -> t.getUserId().equals(userId) && t.getRevokedAt() == null)
                .ifPresent(t -> { t.setRevokedAt(Instant.now()); refreshTokens.save(t); });
    }

    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        if (!passwordHasher.matches(currentPassword, user.getPasswordHash())) {
            throw new ResetPasswordException("current_password_wrong");
        }
        // Registration enforces an 8+ character password; the change flow must
        // not accept anything weaker than that.
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 128) {
            throw new IllegalArgumentException("password_length_invalid");
        }
        user.setPasswordHash(passwordHasher.hash(newPassword));
        userRepository.save(user);
        revokeAllSessions(userId);
    }

    /** Revoke both Mira sessions and refresh tokens after a security-sensitive account change. */
    @Transactional
    public void revokeAllSessions(Long userId) {
        if (userId == null) return;
        sessions.revokeAll(String.valueOf(userId));
        refreshTokens.findByUserIdAndRevokedAtIsNull(userId).forEach(token -> token.setRevokedAt(Instant.now()));
    }

    @Transactional
    public void passwordRecovery(PasswordRecoveryRequest req) {
        String key = "verify:resetPassword:" + req.verificationToken();
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get(key, Map.class)
                .orElseThrow(() -> new ResetPasswordException("verification_token_invalid"));

        String phone = String.valueOf(payload.get("phone"));
        if (!req.phone().equals(phone)) {
            throw new ResetPasswordException("verification_token_invalid");
        }
        cache.evict(key);

        User user = userRepository.findByPhone(phone)
                .orElseThrow(() -> new ResetPasswordException("verification_token_invalid"));

        // Same 8+ character floor as registration/change-password.
        if (req.newPassword() == null || req.newPassword().length() < 8 || req.newPassword().length() > 128) {
            throw new IllegalArgumentException("password_length_invalid");
        }
        user.setPasswordHash(passwordHasher.hash(req.newPassword()));
        if (user.getPhoneVerifiedAt() == null) {
            user.setPhoneVerifiedAt(Instant.now());
        }
        userRepository.save(user);
        revokeAllSessions(user.getUserId());
    }

    public void logout(Long userId, String sessionId) {
        if (sessionId != null && !sessionId.isBlank()) {
            sessions.revoke(new SessionId(sessionId));
        }
    }

    /**
     * Active account sessions (device, platform, created/expiry) for the
     * security panel. `currentSid` (from the browser's stored session id) is
     * echoed back as the `current` flag so the user can tell devices apart.
     */
    @Transactional(readOnly = true)
    public List<Map<String, Object>> listSessions(Long userId, String currentSid) {
        String subject = String.valueOf(userId);
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        for (Session session : sessions.findAll(subject)) {
            if (session.isExpired()) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", session.id().value());
            row.put("created_at", session.createdAt() == null ? null : session.createdAt().toString());
            row.put("expires_at", session.expiresAt() == null ? null : session.expiresAt().toString());
            SessionClient client = session.client();
            row.put("name", client == null ? null : client.name());
            row.put("device", client == null ? null : client.device());
            row.put("platform", client == null ? null : client.platform());
            row.put("current", session.id().value().equals(currentSid));
            items.add(row);
        }
        items.sort((a, b) -> String.valueOf(b.get("created_at")).compareTo(String.valueOf(a.get("created_at"))));
        return items;
    }

    /**
     * Terminate one session (its whole device signature) and every refresh
     * token except the caller's own. Passing the caller's refresh token keeps
     * the current browser logged in while other devices are forced out.
     */
    @Transactional
    public Map<String, Object> terminateSession(Long userId, String sessionId, String keepRefreshToken) {
        String subject = String.valueOf(userId);
        Set<Session> all = sessions.findAll(subject);
        Session target = all.stream()
                .filter(s -> s.id().value().equals(sessionId))
                .findFirst()
                .orElseThrow(() -> new InvalidCredentialsException("session_not_found"));
        // Revoke every session created from the same device signature: refresh
        // tokens mint new session rows, so one device can own several ids.
        String name = target.client() == null ? null : target.client().name();
        String device = target.client() == null ? null : target.client().device();
        String platform = target.client() == null ? null : target.client().platform();
        int revoked = 0;
        for (Session session : all) {
            SessionClient c = session.client();
            boolean sameDevice = c != null
                    && java.util.Objects.equals(c.name(), name)
                    && java.util.Objects.equals(c.device(), device)
                    && java.util.Objects.equals(c.platform(), platform);
            if (sameDevice || session.id().value().equals(sessionId)) {
                sessions.revoke(session.id());
                revoked++;
            }
        }
        // Kill the device's refresh tokens too - the caller may keep its own.
        String keepHash = keepRefreshToken == null || keepRefreshToken.isBlank() ? null : sha256(keepRefreshToken.trim());
        int revokedTokens = 0;
        for (RefreshToken token : refreshTokens.findByUserIdAndRevokedAtIsNull(userId)) {
            if (keepHash != null && token.getTokenHash().equals(keepHash)) continue;
            token.setRevokedAt(Instant.now());
            revokedTokens++;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("ok", true);
        result.put("revoked_sessions", revoked);
        result.put("revoked_refresh_tokens", revokedTokens);
        return result;
    }

    @Transactional
    public void logoutAll(Long userId) {
        sessions.revokeAll(String.valueOf(userId));
        refreshTokens.findByUserIdAndRevokedAtIsNull(userId).forEach(t -> t.setRevokedAt(Instant.now()));
    }

    @Transactional
    public Map<String, Object> updateUsername(Long userId, String rawUsername) {
        if (rawUsername == null) throw new IllegalArgumentException("invalid_username");
        String username = rawUsername.trim();
        if (!username.matches("^[A-Za-z][A-Za-z0-9_]{2,31}$")) {
            throw new IllegalArgumentException("invalid_username");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        if (!username.equals(user.getUsername()) && userRepository.existsByUsername(username)) {
            throw new ConflictException("username_already_exists");
        }
        user.setUsername(username);
        userRepository.save(user);
        return userMap(user);
    }

    public Map<String, Object> me(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InvalidCredentialsException("unauthorized"));
        return userMap(user);
    }

    private AuthResponseDto issueTokens(Authentication authentication, SessionClient client) {
        Long userId = (Long) authentication.principal().getSubject();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new InternalServerException("user_missing"));

        String subject = String.valueOf(userId);
        Session session = sessions.create(subject, client);
        try {
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("sid", session.id().value());
            claims.put("admin", user.isAdmin() || user.isSuperAdmin() || user.isOwner());
            claims.put("superuser", user.isSuperAdmin() || user.isOwner());
            claims.put("owner", user.isOwner());
            claims.put("username", user.getUsername());

            JwtToken jwtToken = jwt.generateToken(
                    new JwtAuthenticationContext(subject, claims, null, java.util.Set.of(), null)
            );

            String refreshRaw = randomToken();
            refreshTokens.save(RefreshToken.builder().userId(userId).tokenHash(sha256(refreshRaw))
                    .expiresAt(Instant.now().plus(Duration.ofDays(30))).build());
            // Daily login tick for the Arena (streaks + login tasks). Best effort:
            // a failure here must never break the actual login.
            try {
                arena.onLogin(userId);
            } catch (RuntimeException ignored) {
            }
            return new AuthResponseDto(
                    jwtToken.rawToken(),
                    "Bearer",
                    session.id().value(),
                    userMap(user),
                    refreshRaw,
                    Duration.ofHours(12).toSeconds()
            );
        } catch (Exception e) {
            sessions.revoke(session.id());
            throw new InternalServerException(e.getMessage());
        }
    }

    private static Map<String, Object> userMap(User user) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", user.getExternalId());
        m.put("database_id", user.getUserId());
        m.put("email", user.getEmail());
        m.put("phone", user.getPhone());
        m.put("username", user.getUsername());
        m.put("avatarUrl", user.getAvatarUrl());
        m.put("avatar_url", user.getAvatarUrl());
        m.put("displayName", user.getDisplayName());
        m.put("isPublisher", user.isPublisher());
        m.put("is_publisher", user.isPublisher());
        m.put("isVerified", user.isVerified());
        m.put("is_verified", user.isVerified());
        m.put("isDeveloper", user.isDeveloperTag());
        m.put("is_developer", user.isDeveloperTag());
        m.put("walletBalance", user.getWalletBalance());
        m.put("wallet_balance", user.getWalletBalance());
        m.put("isAdmin", user.isAdmin() || user.isSuperAdmin() || user.isOwner());
        m.put("is_admin", user.isAdmin() || user.isSuperAdmin() || user.isOwner());
        m.put("isSuperuser", user.isSuperAdmin() || user.isOwner());
        m.put("is_superuser", user.isSuperAdmin() || user.isOwner());
        m.put("isOwner", user.isOwner());
        m.put("is_owner", user.isOwner());
        m.put("email_verified", user.getEmailVerifiedAt() != null);
        m.put("phone_verified", user.getPhoneVerifiedAt() != null);
        m.put("two_factor_enabled", user.getTwoFactorChannel() != null && !"none".equals(user.getTwoFactorChannel()));
        m.put("two_factor_channel", user.getTwoFactorChannel() == null ? "none" : user.getTwoFactorChannel());
        m.put("security_level", user.getTwoFactorChannel() != null && !"none".equals(user.getTwoFactorChannel()) ? "high" : "low");
        m.put("status", user.getStatus());
        return m;
    }

    private String generateOtp() {
        return String.valueOf(random.nextInt(90000) + 10000);
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(
                a.getBytes(StandardCharsets.UTF_8),
                b.getBytes(StandardCharsets.UTF_8)
        );
    }
}
