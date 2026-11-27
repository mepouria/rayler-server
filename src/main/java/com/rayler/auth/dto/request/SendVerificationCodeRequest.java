package com.rayler.auth.dto.request;

import com.rayler.util.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record SendVerificationCodeRequest(
        @NotBlank String phone,
        @NotBlank @Pattern(regexp = "register|resetPassword") String purpose
) {
    public SendVerificationCodeRequest {
        phone = PhoneNormalizer.normalize(phone);
    }
}
