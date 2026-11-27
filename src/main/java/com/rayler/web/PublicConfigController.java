package com.rayler.web;

import com.rayler.settings.SettingsService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/v1/public")
public class PublicConfigController {
    private final SettingsService settings;
    public PublicConfigController(SettingsService settings) { this.settings = settings; }
    @Value("${rayler.website.name:Rayler}") private String websiteName;
    @Value("${rayler.website.support-email:}") private String supportEmail;
    @Value("${rayler.website.support-url:}") private String supportUrl;
    @Value("${rayler.payment.zarinpal-enabled:false}") private boolean paymentEnabled;

    @GetMapping("/config")
    public Map<String,Object> config() {
        Map<String,Object> result = new LinkedHashMap<>();
        result.put("name", websiteName);
        result.put("support_email", supportEmail);
        result.put("support_url", supportUrl);
        result.put("payments_enabled", paymentEnabled);
        result.put("maintenance_mode", settings.maintenanceMode());
        result.putAll(settings.publicFlags());
        return result;
    }
}
