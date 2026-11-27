package com.rayler.web.payment;

import com.rayler.payment.PaymentService;
import com.rayler.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/v1/orders")
public class OrderController {
    private final PaymentService payments;
    private final CurrentUser currentUser;

    public OrderController(PaymentService payments, CurrentUser currentUser) {
        this.payments = payments;
        this.currentUser = currentUser;
    }

    @GetMapping("/mine")
    public Map<String,Object> mine(@RequestParam(defaultValue = "30") int limit,
                                   @RequestParam(defaultValue = "0") int offset) {
        return payments.myOrders(currentUser.requireUserId(), limit, offset);
    }
}
