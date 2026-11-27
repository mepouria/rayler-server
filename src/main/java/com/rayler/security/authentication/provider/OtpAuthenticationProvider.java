package com.rayler.security.authentication.provider;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.ConflictException;
import com.rayler.exception.RegistrationFailedException;
import com.rayler.security.authentication.RaylerPrincipal;
import com.rayler.security.authentication.request.OtpRegisterRequest;
import com.rayler.security.password.PasswordHasher;
import ir.mira.cache.Cache;
import ir.mira.security.authentication.Authentication;
import ir.mira.security.authentication.AuthenticationProvider;
import ir.mira.security.authentication.AuthenticationRequest;
import ir.mira.token.jwt.JwtEngine;
import ir.mira.token.jwt.JwtToken;
import ir.mira.token.validation.TokenValidationResult;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class OtpAuthenticationProvider implements AuthenticationProvider {

    private static final Pattern USERNAME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9_]{2,31}$");

    private final JwtEngine jwtEngine;
    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final Cache cache;

    public OtpAuthenticationProvider(
            JwtEngine jwtEngine,
            UserRepository userRepository,
            PasswordHasher passwordHasher,
            Cache cache
    ) {
        this.jwtEngine = jwtEngine;
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.cache = cache;
    }

    @Override
    public Authentication authenticate(AuthenticationRequest request) {
        if (!(request instanceof OtpRegisterRequest(
                String registerToken, String phone, String username, String password, String referralCode
        ))) {
            throw new IllegalArgumentException("Unsupported authentication request");
        }

        if (!USERNAME.matcher(username).matches()) {
            throw new RegistrationFailedException("invalid_username");
        }
        if (password == null || password.length() < 8) {
            throw new RegistrationFailedException("password_too_short");
        }

        // verification token must exist in redis (one-time)
        String redisKey = "verify:register:" + registerToken;
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = cache.get(redisKey, Map.class).orElse(null);
        if (payload == null) {
            throw new RegistrationFailedException("registration_token_invalid");
        }
        String tokenPhone = String.valueOf(payload.get("phone"));
        if (!phone.equals(tokenPhone)) {
            throw new RegistrationFailedException("registration_token_invalid");
        }
        if (userRepository.existsByPhone(phone) || userRepository.existsByUsername(username)) {
            throw new ConflictException("phone_or_username_already_exists");
        }

        User referrer = null;
        if (referralCode != null && !referralCode.isBlank()) {
            referrer = userRepository.findByReferralCodeIgnoreCase(referralCode.trim())
                    .orElseThrow(() -> new RegistrationFailedException("referral_code_invalid"));
        }

        // Consume the one-time registration token only after all submitted values,
        // including the optional referral code, have passed validation.
        cache.evict(redisKey);

        User user;
        try {
            User newUser = User.builder()
                    .phone(phone)
                    .username(username)
                    .passwordHash(passwordHasher.hash(password))
                    .status("active")
                    .admin(false)
                    .phoneVerifiedAt(Instant.now())
                    .referredByUserId(referrer == null ? null : referrer.getUserId())
                    .build();
            user = userRepository.save(newUser);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException("phone_or_username_already_exists");
        }

        return new Authentication(new RaylerPrincipal(user.getUserId()));
    }

    @Override
    public boolean supports(Class<? extends AuthenticationRequest> requestType) {
        return OtpRegisterRequest.class.isAssignableFrom(requestType);
    }
}
