package com.rayler.auth.dto.request;

import com.rayler.util.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PasswordRecoveryRequest(
        @NotBlank String verificationToken,
        @NotBlank String phone,
        @NotBlank @Size(min = 8, max = 72) String newPassword
) {
    public PasswordRecoveryRequest {
        phone = PhoneNormalizer.normalize(phone);
    }
}
