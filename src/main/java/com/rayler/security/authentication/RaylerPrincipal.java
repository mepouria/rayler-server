package com.rayler.security.authentication;

import ir.mira.security.authentication.AuthenticationPrincipal;

public class RaylerPrincipal implements AuthenticationPrincipal<Long> {
    private final Long userId;

    public RaylerPrincipal(Long userId) {
        this.userId = userId;
    }

    @Override
    public Long getSubject() {
        return userId;
    }
}
