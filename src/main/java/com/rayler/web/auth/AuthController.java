package com.rayler.web.auth;

import com.rayler.auth.dto.request.*;
import com.rayler.auth.dto.response.AuthResponseDto;
import com.rayler.auth.service.AuthService;
import com.rayler.security.CurrentUser;
import com.rayler.security.authentication.request.OtpRegisterRequest;
import com.rayler.security.authentication.request.PasswordLoginRequest;
import com.rayler.security.session.SessionClientFactory;
import com.rayler.util.BaseResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/v1/auth")
public class AuthController {

    private final AuthService authService;
    private final SessionClientFactory sessionClientFactory;
    private final CurrentUser currentUser;

    public AuthController(AuthService authService, SessionClientFactory sessionClientFactory, CurrentUser currentUser) {
        this.authService = authService;
        this.sessionClientFactory = sessionClientFactory;
        this.currentUser = currentUser;
    }

    @PostMapping("/verification-codes")
    public ResponseEntity<?> sendVerificationCode(@Valid @RequestBody SendVerificationCodeRequest request) {
        return BaseResponse.ok(authService.sendVerificationCode(request.phone(), request.purpose()), "verification_code_sent");
    }

    @PostMapping("/verification-codes/verify")
    public ResponseEntity<?> verifyCode(@Valid @RequestBody VerifyOtpRequest request) {
        return BaseResponse.ok(
                authService.validateOtp(request.phone(), request.purpose(), request.code()),
                "verification_code_verified"
        );
    }

    @PostMapping("/register")
    public ResponseEntity<?> register(@RequestBody Map<String, Object> body, HttpServletRequest httpRequest) {
        var client = sessionClientFactory.from(httpRequest);
        AuthResponseDto response;
        if (body.containsKey("registerToken") || body.containsKey("register_token")) {
            String token = String.valueOf(body.getOrDefault("registerToken", body.get("register_token")));
            String phone = String.valueOf(body.get("phone"));
            String username = String.valueOf(body.get("username"));
            String password = String.valueOf(body.get("password"));
            String referralCode = body.get("referralCode") == null ? null : String.valueOf(body.get("referralCode")).trim();
            response = authService.register(new OtpRegisterRequest(token, phone, username, password, referralCode), client);
        } else {
            response = authService.registerDirect(
                    body.get("email") == null ? null : String.valueOf(body.get("email")),
                    body.get("phone") == null ? null : String.valueOf(body.get("phone")),
                    body.get("password") == null ? null : String.valueOf(body.get("password")),
                    client
            );
        }
        return ResponseEntity.ok(response);
    }

    @PostMapping("/login")
    public Object login(@Valid @RequestBody IdentifierLoginRequest request, HttpServletRequest httpRequest) {
        // identifier is matched against username first, then phone. Email login is disabled.
        return authService.loginByIdentifier(
                request.identifier(),
                null,
                request.password(),
                sessionClientFactory.from(httpRequest)
        );
    }

    /** Login step 2 for accounts with two-factor authentication enabled. */
    @PostMapping("/login/2fa")
    public ResponseEntity<?> loginTwoFactor(@Valid @RequestBody TwoFactorLoginRequest request, HttpServletRequest httpRequest) {
        return ResponseEntity.ok(authService.loginTwoFactor(
                request.challengeToken(), request.code(), sessionClientFactory.from(httpRequest)));
    }

    /** Enables two-factor authentication on the chosen verified channel (email | phone). */
    @PostMapping("/2fa/enable")
    public ResponseEntity<?> enableTwoFactor(@Valid @RequestBody TwoFactorSettingsRequest request) {
        return ResponseEntity.ok(authService.enableTwoFactor(
                currentUser.requireUserId(), request.channel(), request.password()));
    }

    /** Disables two-factor authentication (password required). */
    @PostMapping("/2fa/disable")
    public ResponseEntity<?> disableTwoFactor(@Valid @RequestBody TwoFactorSettingsRequest request) {
        return ResponseEntity.ok(authService.disableTwoFactor(
                currentUser.requireUserId(), request.password()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@RequestBody Map<String, Object> body, HttpServletRequest httpRequest) {
        String token = String.valueOf(body.getOrDefault("refresh_token", body.get("refreshToken")));
        return ResponseEntity.ok(authService.refresh(token, sessionClientFactory.from(httpRequest)));
    }

    @GetMapping("/me")
    public ResponseEntity<?> me() {
        return ResponseEntity.ok(authService.me(currentUser.requireUserId()));
    }

    @PatchMapping("/profile")
    public ResponseEntity<?> updateProfile(@RequestBody Map<String, Object> body) {
        Object raw = body == null ? null : body.get("username");
        return ResponseEntity.ok(authService.updateUsername(
                currentUser.requireUserId(), raw == null ? null : String.valueOf(raw)
        ));
    }

    /** Active account sessions for the security panel (device, platform, current flag). */
    @GetMapping("/sessions")
    public ResponseEntity<?> sessions(@RequestParam(required = false, name = "current") String currentSid) {
        Long userId = currentUser.requireUserId();
        return ResponseEntity.ok(Map.of("items", authService.listSessions(userId, currentSid)));
    }

    /** Terminate a session / device and force its refresh tokens out. */
    @PostMapping("/sessions/{sessionId}/revoke")
    public ResponseEntity<?> revokeSession(@PathVariable String sessionId,
                                           @RequestBody(required = false) Map<String, Object> body) {
        Long userId = currentUser.requireUserId();
        String keepRefresh = body == null ? null : string(body.getOrDefault("refresh_token", body.get("refreshToken")));
        return ResponseEntity.ok(authService.terminateSession(userId, sessionId, keepRefresh));
    }

    @PostMapping("/logout")
    public ResponseEntity<?> logout(@RequestBody(required = false) Map<String, Object> body) {
        Long userId = currentUser.requireUserId();
        if (body != null && Boolean.parseBoolean(String.valueOf(body.getOrDefault("all_sessions", body.get("allSessions"))))) {
            authService.logoutAll(userId);
            return ResponseEntity.ok(Map.of("ok", true, "revoked", "all"));
        }
        String sessionId = body == null ? null : string(body.getOrDefault("sessionId", body.get("session_id")));
        String refreshToken = body == null ? null : string(body.getOrDefault("refresh_token", body.get("refreshToken")));
        authService.logout(userId, sessionId);
        authService.revokeRefreshToken(userId, refreshToken);
        return ResponseEntity.ok(Map.of("ok", true, "revoked", "one"));
    }

    @PostMapping("/logout-all")
    public ResponseEntity<?> logoutAll() {
        authService.logoutAll(currentUser.requireUserId());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password/change")
    public ResponseEntity<Void> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        authService.changePassword(currentUser.requireUserId(), request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password/forgot")
    public ResponseEntity<?> forgot(@Valid @RequestBody SendVerificationCodeRequest request) {
        // reuse same endpoint shape with purpose forced
        return BaseResponse.ok(
                authService.sendVerificationCode(request.phone(), "resetPassword"),
                "if_account_exists_otp_sent"
        );
    }

    @PostMapping("/password/recovery")
    public ResponseEntity<Void> recoverPassword(@Valid @RequestBody PasswordRecoveryRequest request) {
        authService.passwordRecovery(request);
        return ResponseEntity.noContent().build();
    }
    private static String string(Object value) { return value == null ? null : String.valueOf(value); }
}

