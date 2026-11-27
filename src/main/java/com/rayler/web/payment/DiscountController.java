package com.rayler.web.payment;

import com.rayler.payment.DiscountService;
import com.rayler.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Public discount preview for the checkout flow (requires login). */
@RestController
@RequestMapping("/v1/discounts")
public class DiscountController {

    private final DiscountService discounts;
    private final CurrentUser currentUser;

    public DiscountController(DiscountService discounts, CurrentUser currentUser) {
        this.discounts = discounts;
        this.currentUser = currentUser;
    }

    @GetMapping("/validate")
    public ResponseEntity<?> validate(@RequestParam("code") String code,
                                      @RequestParam(name = "amount", defaultValue = "0") long amount,
                                      @RequestParam(name = "currency", required = false) String currency,
                                      @RequestParam(name = "product_ids", required = false) String productIds) {
        Long userId = currentUser.requireUserId();
        java.util.List<String> codes = productIds == null || productIds.isBlank() ? java.util.List.of()
                : java.util.Arrays.stream(productIds.split(",")).map(String::trim).filter(v -> !v.isBlank()).toList();
        return ResponseEntity.ok(discounts.validate(code, amount, currency, userId, codes));
    }
}
