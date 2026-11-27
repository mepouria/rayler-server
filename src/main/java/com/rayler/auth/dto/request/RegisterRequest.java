package com.rayler.auth.dto.request;

import com.rayler.util.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank String registerToken,
        @NotBlank String phone,
        @NotBlank @Size(min = 3, max = 32) String username,
        @NotBlank @Size(min = 8, max = 72) String password
) {
    public RegisterRequest {
        phone = PhoneNormalizer.normalize(phone);
    }
}
