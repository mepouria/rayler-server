package com.rayler.web.payment;

import com.rayler.payment.PaymentService;
import com.rayler.security.CurrentUser;
import com.rayler.wallet.WalletService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import java.util.Map;

@RestController
public class PaymentController {
    private final PaymentService payments;
    private final WalletService wallet;
    private final CurrentUser currentUser;
    @Value("${rayler.payment.website-url:http://localhost:5173}") private String websiteUrl;
    public PaymentController(PaymentService payments, WalletService wallet, CurrentUser currentUser) { this.payments=payments; this.wallet=wallet; this.currentUser=currentUser; }

    @PostMapping("/v1/checkout")
    public Map<String,Object> checkout(@RequestBody Map<String,Object> body) {
        return payments.checkout(currentUser.requireUserId(), body);
    }

    @GetMapping("/v1/payment/callback")
    public ResponseEntity<Void> callback(@RequestParam(name="Authority") String authority,
                                         @RequestParam(name="Status") String status) {
        Map<String,Object> result=payments.verifyPayment(authority,status);
        String base=websiteUrl;
        String target;
        if (Boolean.TRUE.equals(result.get("ok"))) target = base + "/purchase/success?order=" + result.get("order_id");
        else target = base + "/purchase/failed?reason=" + result.getOrDefault("error","payment_failed");
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION,target).build();
    }

    @GetMapping("/v1/payment/mock-callback")
    public Object mockCallback(@RequestParam("authority") String authority,
                               @RequestParam(name="wallet", required=false, defaultValue="false") boolean walletFlow) {
        if (walletFlow) {
            return wallet.verifyTopup(authority, "OK");
        }
        return payments.verifyPayment(authority,"OK");
    }

    /** Gateway callback for wallet top-ups. */
    @GetMapping("/v1/payment/wallet-callback")
    public ResponseEntity<Void> walletCallback(@RequestParam(name="Authority") String authority,
                                               @RequestParam(name="Status") String status) {
        Map<String,Object> result = wallet.verifyTopup(authority, status);
        String target = websiteUrl + "/account/wallet?topup=" + (Boolean.TRUE.equals(result.get("ok")) ? "success" : "failed");
        return ResponseEntity.status(HttpStatus.FOUND).header(HttpHeaders.LOCATION, target).build();
    }

    @GetMapping("/v1/payment/orders/{orderId}/license-keys")
    public Map<String,Object> licenseKeys(@PathVariable("orderId") String orderId) {
        return payments.getOrderLicenseKeys(currentUser.requireUserId(),orderId);
    }
}
