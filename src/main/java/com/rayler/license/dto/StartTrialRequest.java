package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record StartTrialRequest(
        @JsonProperty("product_id") @NotBlank @Size(max = 64) String productId,
        @JsonProperty("hwid") @NotBlank @Size(min = 16, max = 128) String hwid,
        @JsonProperty("machine_name") @Size(max = 128) String machineName,
        @JsonProperty("os_version") @Size(max = 64) String osVersion,
        @JsonProperty("client_version") @Size(max = 32) String clientVersion
) { }
