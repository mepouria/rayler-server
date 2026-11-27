package com.rayler.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Enables/disables two-factor authentication for the current account. */
public record TwoFactorSettingsRequest(
        @Pattern(regexp = "none|email|phone", message = "{error.field-required}")
        String channel,
        @NotBlank(message = "{error.password-required}")
        @Size(min = 8, max = 128, message = "{error.password-length}")
        String password
) {
}
