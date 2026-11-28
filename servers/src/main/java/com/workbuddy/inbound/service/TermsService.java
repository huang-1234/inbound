package com.workbuddy.inbound.service;

import com.workbuddy.inbound.common.Common.BizException;
import com.workbuddy.inbound.common.Common.ErrorCode;
import com.workbuddy.inbound.repository.TradeRepository;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Service
public class TermsService {
    private final TradeRepository repo;

    public TermsService(TradeRepository repo) { this.repo = repo; }

    public Map<String, Object> terms(String scene, String lang) {
        Map<String, Object> meta = repo.findTermsMeta(scene, lang);
        if (meta == null) throw new BizException(ErrorCode.TERMS_LANG_UNAVAILABLE);
        String version = String.valueOf(meta.get("version"));
        List<Map<String, Object>> sections = repo.findTermSections(version, lang);
        Map<String, Object> data = new HashMap<>();
        data.put("scene", scene);
        data.put("lang", lang);
        data.put("version", version);
        data.put("effectiveAt", meta.get("effectiveAt"));
        data.put("approvedBy", meta.get("approvedBy"));
        data.put("sections", sections);
        data.put("serverTime", System.currentTimeMillis());
        return data;
    }
}
