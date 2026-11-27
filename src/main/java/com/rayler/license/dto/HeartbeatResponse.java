package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;

public record HeartbeatResponse(
        @JsonProperty("valid") boolean valid,
        @JsonProperty("expires_at") String expiresAt,
        @JsonProperty("product_id") String productId,
        @JsonProperty("features") List<String> features,
        @JsonProperty("jwt") String jwt
) {
    public static HeartbeatResponse invalid() {
        return new HeartbeatResponse(false, null, null, null, null);
    }
}
