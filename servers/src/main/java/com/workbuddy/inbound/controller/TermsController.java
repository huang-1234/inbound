package com.workbuddy.inbound.controller;

import com.workbuddy.inbound.common.Common.ApiResponse;
import com.workbuddy.inbound.service.TermsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class TermsController {
    private final TermsService termsService;

    public TermsController(TermsService termsService) { this.termsService = termsService; }

    @GetMapping("/terms")
    public ApiResponse<Map<String, Object>> terms(@RequestParam(defaultValue = "BOOKING") String scene,
                                                  @RequestParam String lang) {
        return ApiResponse.ok(termsService.terms(scene, lang));
    }
}
