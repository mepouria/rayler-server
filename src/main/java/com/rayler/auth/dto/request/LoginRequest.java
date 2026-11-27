package com.rayler.auth.dto.request;

import com.rayler.util.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record LoginRequest(
        @NotBlank String phone,
        @NotBlank @Size(min = 1, max = 72) String password
) {
    public LoginRequest {
        phone = PhoneNormalizer.normalize(phone);
    }
}
