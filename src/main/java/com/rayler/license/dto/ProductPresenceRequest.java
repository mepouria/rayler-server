package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Product-process liveness ping; separate from the license/launcher heartbeat. */
public record ProductPresenceRequest(
        @JsonProperty("jwt") @NotBlank String jwt,
        @JsonProperty("hwid") @NotBlank @Size(min = 16, max = 128) String hwid,
        @JsonProperty("product_id") @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{1,64}") String productId,
        @JsonProperty("client_version") @NotBlank
        @Pattern(regexp = "[A-Za-z0-9][A-Za-z0-9._+-]{0,31}") String clientVersion
) { }
