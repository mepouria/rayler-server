package com.rayler.auth.dto.request;

import com.rayler.util.PhoneNormalizer;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record VerifyOtpRequest(
        @NotBlank String phone,
        @NotBlank @Pattern(regexp = "register|resetPassword") String purpose,
        @NotBlank @Pattern(regexp = "\\d{5}") String code
) {
    public VerifyOtpRequest {
        phone = PhoneNormalizer.normalize(phone);
    }
}
