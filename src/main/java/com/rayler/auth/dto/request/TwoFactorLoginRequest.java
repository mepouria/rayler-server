package com.rayler.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Login step 2: completes a two-factor challenge with the one-time code. */
public record TwoFactorLoginRequest(
        @NotBlank(message = "{error.field-required}")
        String challengeToken,
        @NotBlank(message = "{error.field-required}")
        @Size(min = 4, max = 8, message = "{error.field-required}")
        String code
) {
}
