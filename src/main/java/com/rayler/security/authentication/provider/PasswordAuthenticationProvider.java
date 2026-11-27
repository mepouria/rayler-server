package com.rayler.security.authentication.provider;

import com.rayler.domain.user.User;
import com.rayler.domain.user.UserRepository;
import com.rayler.exception.AccountBannedException;
import com.rayler.exception.InvalidCredentialsException;
import com.rayler.security.authentication.RaylerPrincipal;
import com.rayler.security.authentication.request.PasswordLoginRequest;
import com.rayler.security.password.PasswordHasher;
import com.rayler.util.MessageUtil;
import ir.mira.security.authentication.Authentication;
import ir.mira.security.authentication.AuthenticationProvider;
import ir.mira.security.authentication.AuthenticationRequest;
import org.springframework.stereotype.Component;

@Component
public class PasswordAuthenticationProvider implements AuthenticationProvider {

    private final UserRepository userRepository;
    private final PasswordHasher passwordHasher;
    private final MessageUtil messages;

    public PasswordAuthenticationProvider(UserRepository userRepository, PasswordHasher passwordHasher, MessageUtil messages) {
        this.userRepository = userRepository;
        this.passwordHasher = passwordHasher;
        this.messages = messages;
    }

    @Override
    public Authentication authenticate(AuthenticationRequest request) {
        if (!(request instanceof PasswordLoginRequest(String phone, String password))) {
            throw new IllegalArgumentException("Unsupported authentication request");
        }

        User user = userRepository.findByPhone(phone)
                .orElseThrow(() -> new InvalidCredentialsException("invalid_credentials"));

        if ("banned".equals(user.getStatus())) {
            throw new AccountBannedException(banMessage(user));
        }

        if (!"active".equals(user.getStatus())) {
            throw new InvalidCredentialsException("account_not_active");
        }

        if (!passwordHasher.matches(password, user.getPasswordHash())) {
            throw new InvalidCredentialsException("invalid_credentials");
        }

        return new Authentication(new RaylerPrincipal(user.getUserId()));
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

    @Override
    public boolean supports(Class<? extends AuthenticationRequest> requestType) {
        return PasswordLoginRequest.class.isAssignableFrom(requestType);
    }
}
