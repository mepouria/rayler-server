package com.rayler.security.authentication.request;

import ir.mira.security.authentication.AuthenticationRequest;

public record PasswordLoginRequest(String phone, String password) implements AuthenticationRequest {
}
