package com.rayler.web.admin;

import com.rayler.notification.NotificationService;
import com.rayler.security.CurrentUser;
import ir.mira.authorization.MiraAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

@RestController
@RequestMapping("/v1/admin/notifications")
@MiraAuthorize(roles={"admin","superuser"})
public class AdminNotificationController {
    private final NotificationService service; private final CurrentUser current;
    public AdminNotificationController(NotificationService service,CurrentUser current){this.service=service;this.current=current;}
    @GetMapping("/recipients") public Map<String,Object> recipients(@RequestParam(required=false) String q){current.requireAdmin();return service.searchRecipients(q);}
    @GetMapping("/fields") public Map<String,Object> fields(){current.requireAdmin();return service.templateFields();}
    @PostMapping public Map<String,Object> send(@RequestBody Map<String,Object> body){return service.adminSend(current.requireAdmin().getUserId(),body);}
}
