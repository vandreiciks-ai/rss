package com.rss.controller;

import com.rss.service.AdminGuard;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Lets the UI decide whether to show "Manage feeds" and "Refresh feeds". The server still checks every change. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AdminGuard adminGuard;

    public AdminController(AdminGuard adminGuard) {
        this.adminGuard = adminGuard;
    }

    @GetMapping("/status")
    public Map<String, Boolean> status(HttpServletRequest request) {
        return Map.of("admin", adminGuard.isAdmin(request));
    }
}
