package com.rayler.web;

import com.rayler.license.token.LicenseJwtService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class PublicKeyController {

    private final LicenseJwtService licenseJwt;

    public PublicKeyController(LicenseJwtService licenseJwt) {
        this.licenseJwt = licenseJwt;
    }

    @GetMapping("/v1/public-key")
    public Map<String, String> publicKey() {
        return Map.of("pem", licenseJwt.publicKeyPem());
    }
}

