package com.smartcart.controller;

import com.smartcart.model.User;
import com.smartcart.service.MembershipService;
import com.smartcart.web.Body;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Membership endpoints. Spring Security already guarantees a logged-in user here. */
@RestController
@RequestMapping("/api/user")
public class MembershipController {

    private final MembershipService membershipService;

    public MembershipController(MembershipService membershipService) {
        this.membershipService = membershipService;
    }

    @GetMapping("/membership")
    public Map<String, Object> membership(@AuthenticationPrincipal User user) {
        return membershipService.membership(user);
    }

    /** Downgrade only. Asking for PREMIUM or VIP here is refused (that used to be free). */
    @PostMapping("/upgrade")
    public Map<String, Object> changeTier(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        User u = membershipService.downgradeToRegular(user, Body.str(body, "customerType"));
        return Map.of("success", true, "user", u);
    }

    @PostMapping("/upgrade/paid")
    public Map<String, Object> upgradePaid(@AuthenticationPrincipal User user, @RequestBody Map<String, Object> body) {
        return membershipService.upgradePaid(user, Body.str(body, "customerType"), Body.str(body, "paymentMethod"));
    }

    @PostMapping("/membership/cancel")
    public Map<String, Object> cancel(@AuthenticationPrincipal User user, @RequestBody(required = false) Map<String, Object> body) {
        User u = membershipService.cancel(user, Body.str(body, "reason"));
        return Map.of("success", true, "user", u, "tier", "REGULAR");
    }
}
