package com.rayler.auth.dto.response;

import java.util.Map;
import com.fasterxml.jackson.annotation.JsonProperty;

public record AuthResponseDto(
        String accessToken,
        String tokenType,
        String sessionId,
        Map<String, Object> user,
        String refreshToken,
        long expiresIn
) {
    @JsonProperty("access_token") public String accessTokenSnake() { return accessToken; }
    @JsonProperty("token_type") public String tokenTypeSnake() { return tokenType; }
    @JsonProperty("refresh_token") public String refreshTokenSnake() { return refreshToken; }
    @JsonProperty("expires_in") public long expiresInSnake() { return expiresIn; }
}
