package com.rayler.license.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;

public record RemoveLicenseMemberRequest(
        @JsonProperty("account_id") @NotBlank String accountId
) { }
