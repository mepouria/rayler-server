package com.rayler.auth.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Login step 1: identifier is the username or the phone number (email login is disabled). */
public record IdentifierLoginRequest(
        @NotBlank(message = "{error.identifier-required}")
        String identifier,
        @NotBlank(message = "{error.password-required}")
        @Size(min = 1, max = 128, message = "{error.password-length}")
        String password
) {
}
