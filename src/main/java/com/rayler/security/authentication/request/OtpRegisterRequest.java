package com.rayler.security.authentication.request;

import ir.mira.security.authentication.AuthenticationRequest;

public record OtpRegisterRequest(
        String registerToken,
        String phone,
        String username,
        String password,
        String referralCode
) implements AuthenticationRequest {
}
