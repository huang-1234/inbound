package com.workbuddy.inbound.domain;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class Model {
    private Model() {}

    public static class HotelInfo {
        private String hotelId;
        private String nameOriginal;
        private String addressOriginal;
        private String nameEn;
        private String phoneIntl;
        private String timezone;
        private boolean acceptsForeignGuest;
        private List<String> allowedDocTypes = new ArrayList<>();
        private long nightlyMinor;
        private long taxPerNightMinor;

        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getNameOriginal() { return nameOriginal; }
        public void setNameOriginal(String nameOriginal) { this.nameOriginal = nameOriginal; }
        public String getAddressOriginal() { return addressOriginal; }
        public void setAddressOriginal(String addressOriginal) { this.addressOriginal = addressOriginal; }
        public String getNameEn() { return nameEn; }
        public void setNameEn(String nameEn) { this.nameEn = nameEn; }
        public String getPhoneIntl() { return phoneIntl; }
        public void setPhoneIntl(String phoneIntl) { this.phoneIntl = phoneIntl; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
        public boolean isAcceptsForeignGuest() { return acceptsForeignGuest; }
        public void setAcceptsForeignGuest(boolean acceptsForeignGuest) { this.acceptsForeignGuest = acceptsForeignGuest; }
        public List<String> getAllowedDocTypes() { return allowedDocTypes; }
        public void setAllowedDocTypes(List<String> allowedDocTypes) { this.allowedDocTypes = allowedDocTypes; }
        public long getNightlyMinor() { return nightlyMinor; }
        public void setNightlyMinor(long nightlyMinor) { this.nightlyMinor = nightlyMinor; }
        public long getTaxPerNightMinor() { return taxPerNightMinor; }
        public void setTaxPerNightMinor(long taxPerNightMinor) { this.taxPerNightMinor = taxPerNightMinor; }
    }

    public static class FxRate {
        private String rateId;
        private String base;
        private String quote;
        private BigDecimal rate;
        private long lockedAt;
        private long validUntil;

        public String getRateId() { return rateId; }
        public void setRateId(String rateId) { this.rateId = rateId; }
        public String getBase() { return base; }
        public void setBase(String base) { this.base = base; }
        public String getQuote() { return quote; }
        public void setQuote(String quote) { this.quote = quote; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public long getLockedAt() { return lockedAt; }
        public void setLockedAt(long lockedAt) { this.lockedAt = lockedAt; }
        public long getValidUntil() { return validUntil; }
        public void setValidUntil(long validUntil) { this.validUntil = validUntil; }
    }

    public static class Quote {
        private String quoteId;
        private long userId;
        private String hotelId;
        private String roomTypeId;
        private long checkInAt;
        private long checkOutAt;
        private int guestCount;
        private String displayCurrency;
        private long totalMinor;
        private String currency;
        private String rateId;
        private BigDecimal rate;
        private long lockedAt;
        private long expireAt;
        private String holdToken;
        private String policyId;
        private int policyVersion;
        private String termsVersion;
        private long createdAt;

        public String getQuoteId() { return quoteId; }
        public void setQuoteId(String quoteId) { this.quoteId = quoteId; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getRoomTypeId() { return roomTypeId; }
        public void setRoomTypeId(String roomTypeId) { this.roomTypeId = roomTypeId; }
        public long getCheckInAt() { return checkInAt; }
        public void setCheckInAt(long checkInAt) { this.checkInAt = checkInAt; }
        public long getCheckOutAt() { return checkOutAt; }
        public void setCheckOutAt(long checkOutAt) { this.checkOutAt = checkOutAt; }
        public int getGuestCount() { return guestCount; }
        public void setGuestCount(int guestCount) { this.guestCount = guestCount; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public long getTotalMinor() { return totalMinor; }
        public void setTotalMinor(long totalMinor) { this.totalMinor = totalMinor; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getRateId() { return rateId; }
        public void setRateId(String rateId) { this.rateId = rateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public long getLockedAt() { return lockedAt; }
        public void setLockedAt(long lockedAt) { this.lockedAt = lockedAt; }
        public long getExpireAt() { return expireAt; }
        public void setExpireAt(long expireAt) { this.expireAt = expireAt; }
        public String getHoldToken() { return holdToken; }
        public void setHoldToken(String holdToken) { this.holdToken = holdToken; }
        public String getPolicyId() { return policyId; }
        public void setPolicyId(String policyId) { this.policyId = policyId; }
        public int getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(int policyVersion) { this.policyVersion = policyVersion; }
        public String getTermsVersion() { return termsVersion; }
        public void setTermsVersion(String termsVersion) { this.termsVersion = termsVersion; }
        public long getCreatedAt() { return createdAt; }
        public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
    }

    /** 契约 §2.4：plain 金额只有 amount/currency；display 金额才带汇率三件套。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class MoneyAmount {
        private long amount;
        private String currency;
        private String fxRateId;
        private BigDecimal rate;
        private Long lockedAt;

        public MoneyAmount() {}
        public MoneyAmount(long amount, String currency) {
            this.amount = amount;
            this.currency = currency;
        }
        public long getAmount() { return amount; }
        public void setAmount(long amount) { this.amount = amount; }
        public String getCurrency() { return currency; }
        public void setCurrency(String currency) { this.currency = currency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public Long getLockedAt() { return lockedAt; }
        public void setLockedAt(Long lockedAt) { this.lockedAt = lockedAt; }
    }

    public static class PolicyRule {
        private String penaltyType;
        private int beforeHours;
        private long feeMinor;
        private String feeCurrency;

        public String getPenaltyType() { return penaltyType; }
        public void setPenaltyType(String penaltyType) { this.penaltyType = penaltyType; }
        public int getBeforeHours() { return beforeHours; }
        public void setBeforeHours(int beforeHours) { this.beforeHours = beforeHours; }
        public long getFeeMinor() { return feeMinor; }
        public void setFeeMinor(long feeMinor) { this.feeMinor = feeMinor; }
        public String getFeeCurrency() { return feeCurrency; }
        public void setFeeCurrency(String feeCurrency) { this.feeCurrency = feeCurrency; }
    }

    public static class CancelPolicy {
        private String policyId;
        private int version;
        private List<PolicyRule> rules = new ArrayList<>();
        private String rulesJson;
        private String deadlineRule;
        private String timezone;

        public String getPolicyId() { return policyId; }
        public void setPolicyId(String policyId) { this.policyId = policyId; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public List<PolicyRule> getRules() { return rules; }
        public void setRules(List<PolicyRule> rules) { this.rules = rules; }
        public String getRulesJson() { return rulesJson; }
        public void setRulesJson(String rulesJson) { this.rulesJson = rulesJson; }
        public String getDeadlineRule() { return deadlineRule; }
        public void setDeadlineRule(String deadlineRule) { this.deadlineRule = deadlineRule; }
        public String getTimezone() { return timezone; }
        public void setTimezone(String timezone) { this.timezone = timezone; }
    }

    public static class Guest {
        private String givenName;
        private String surname;
        private String docType;
        private String docNo;
        private String docNoMask;
        private String docNoHash;
        private String nationality;
        private String issuingCountry;
        private long docExpireAt;
        private boolean primary;

        public String getGivenName() { return givenName; }
        public void setGivenName(String givenName) { this.givenName = givenName; }
        public String getSurname() { return surname; }
        public void setSurname(String surname) { this.surname = surname; }
        public String getDocType() { return docType; }
        public void setDocType(String docType) { this.docType = docType; }
        public String getDocNo() { return docNo; }
        public void setDocNo(String docNo) { this.docNo = docNo; }
        public String getDocNoMask() { return docNoMask; }
        public void setDocNoMask(String docNoMask) { this.docNoMask = docNoMask; }
        public String getDocNoHash() { return docNoHash; }
        public void setDocNoHash(String docNoHash) { this.docNoHash = docNoHash; }
        public String getNationality() { return nationality; }
        public void setNationality(String nationality) { this.nationality = nationality; }
        public String getIssuingCountry() { return issuingCountry; }
        public void setIssuingCountry(String issuingCountry) { this.issuingCountry = issuingCountry; }
        public long getDocExpireAt() { return docExpireAt; }
        public void setDocExpireAt(long docExpireAt) { this.docExpireAt = docExpireAt; }
        public boolean isPrimary() { return primary; }
        public void setPrimary(boolean primary) { this.primary = primary; }
    }

    public static class Order {
        private long id;
        private String orderNo;
        private long userId;
        private String hotelId;
        private String roomTypeId;
        private String status;
        private int version;
        private String quoteId;
        private long checkInAt;
        private long checkOutAt;
        private String hotelTz;
        private String displayTz;
        private String displayLang;
        private String displayCurrency;
        private String payCurrency;
        private long totalAmountMinor;
        private String totalCurrency;
        private long payAmountMinor;
        private String fxRateId;
        private BigDecimal fxRate;
        private long fxLockedAt;
        private String termsVersion;
        private String acceptedLang;
        private int cancelPolicyVersion;
        private Long paidAt;
        private long createdAt;
        private long updatedAt;

        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getOrderNo() { return orderNo; }
        public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getHotelId() { return hotelId; }
        public void setHotelId(String hotelId) { this.hotelId = hotelId; }
        public String getRoomTypeId() { return roomTypeId; }
        public void setRoomTypeId(String roomTypeId) { this.roomTypeId = roomTypeId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public String getQuoteId() { return quoteId; }
        public void setQuoteId(String quoteId) { this.quoteId = quoteId; }
        public long getCheckInAt() { return checkInAt; }
        public void setCheckInAt(long checkInAt) { this.checkInAt = checkInAt; }
        public long getCheckOutAt() { return checkOutAt; }
        public void setCheckOutAt(long checkOutAt) { this.checkOutAt = checkOutAt; }
        public String getHotelTz() { return hotelTz; }
        public void setHotelTz(String hotelTz) { this.hotelTz = hotelTz; }
        public String getDisplayTz() { return displayTz; }
        public void setDisplayTz(String displayTz) { this.displayTz = displayTz; }
        public String getDisplayLang() { return displayLang; }
        public void setDisplayLang(String displayLang) { this.displayLang = displayLang; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public long getTotalAmountMinor() { return totalAmountMinor; }
        public void setTotalAmountMinor(long totalAmountMinor) { this.totalAmountMinor = totalAmountMinor; }
        public String getTotalCurrency() { return totalCurrency; }
        public void setTotalCurrency(String totalCurrency) { this.totalCurrency = totalCurrency; }
        public long getPayAmountMinor() { return payAmountMinor; }
        public void setPayAmountMinor(long payAmountMinor) { this.payAmountMinor = payAmountMinor; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getFxRate() { return fxRate; }
        public void setFxRate(BigDecimal fxRate) { this.fxRate = fxRate; }
        public long getFxLockedAt() { return fxLockedAt; }
        public void setFxLockedAt(long fxLockedAt) { this.fxLockedAt = fxLockedAt; }
        public String getTermsVersion() { return termsVersion; }
        public void setTermsVersion(String termsVersion) { this.termsVersion = termsVersion; }
        public String getAcceptedLang() { return acceptedLang; }
        public void setAcceptedLang(String acceptedLang) { this.acceptedLang = acceptedLang; }
        public int getCancelPolicyVersion() { return cancelPolicyVersion; }
        public void setCancelPolicyVersion(int cancelPolicyVersion) { this.cancelPolicyVersion = cancelPolicyVersion; }
        public Long getPaidAt() { return paidAt; }
        public void setPaidAt(Long paidAt) { this.paidAt = paidAt; }
        public long getCreatedAt() { return createdAt; }
        public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }
        public long getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    }

    public static class Refund {
        private long id;
        private String refundNo;
        private long orderId;
        private long userId;
        private String status;
        private int version;
        private long penaltyMinor;
        private long refundCnyMinor;
        private long refundDisplayMinor;
        private String displayCurrency;
        private long payAmountMinor;
        private String payCurrency;
        private String fxRateId;
        private String fxMode;
        private String cancelReasonCode;
        private long requestedAt;
        private long updatedAt;

        public long getId() { return id; }
        public void setId(long id) { this.id = id; }
        public String getRefundNo() { return refundNo; }
        public void setRefundNo(String refundNo) { this.refundNo = refundNo; }
        public long getOrderId() { return orderId; }
        public void setOrderId(long orderId) { this.orderId = orderId; }
        public long getUserId() { return userId; }
        public void setUserId(long userId) { this.userId = userId; }
        public String getStatus() { return status; }
        public void setStatus(String status) { this.status = status; }
        public int getVersion() { return version; }
        public void setVersion(int version) { this.version = version; }
        public long getPenaltyMinor() { return penaltyMinor; }
        public void setPenaltyMinor(long penaltyMinor) { this.penaltyMinor = penaltyMinor; }
        public long getRefundCnyMinor() { return refundCnyMinor; }
        public void setRefundCnyMinor(long refundCnyMinor) { this.refundCnyMinor = refundCnyMinor; }
        public long getRefundDisplayMinor() { return refundDisplayMinor; }
        public void setRefundDisplayMinor(long refundDisplayMinor) { this.refundDisplayMinor = refundDisplayMinor; }
        public String getDisplayCurrency() { return displayCurrency; }
        public void setDisplayCurrency(String displayCurrency) { this.displayCurrency = displayCurrency; }
        public long getPayAmountMinor() { return payAmountMinor; }
        public void setPayAmountMinor(long payAmountMinor) { this.payAmountMinor = payAmountMinor; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public String getFxMode() { return fxMode; }
        public void setFxMode(String fxMode) { this.fxMode = fxMode; }
        public String getCancelReasonCode() { return cancelReasonCode; }
        public void setCancelReasonCode(String cancelReasonCode) { this.cancelReasonCode = cancelReasonCode; }
        public long getRequestedAt() { return requestedAt; }
        public void setRequestedAt(long requestedAt) { this.requestedAt = requestedAt; }
        public long getUpdatedAt() { return updatedAt; }
        public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }
    }

    public static class TimelineEvent {
        private String eventCode;
        private long at;
        private Map<String, Object> params = new HashMap<>();
        public TimelineEvent() {}
        public TimelineEvent(String eventCode, long at) { this.eventCode = eventCode; this.at = at; }
        public String getEventCode() { return eventCode; }
        public void setEventCode(String eventCode) { this.eventCode = eventCode; }
        public long getAt() { return at; }
        public void setAt(long at) { this.at = at; }
        public Map<String, Object> getParams() { return params; }
        public void setParams(Map<String, Object> params) { this.params = params; }
    }

    public static class CancelPreview {
        private long calculatedAt;
        private long freeCancelDeadlineAt;
        private boolean freeCancel;
        private String penaltyType;
        private long penaltyMinor;
        private long refundCnyMinor;
        private long refundDisplayMinor;
        private long refundPayMinor;
        private String payCurrency;
        private String fxRateId;
        private BigDecimal rate;
        private String fxMode;
        private int policyVersion;
        private String deadlineRule;

        public long getCalculatedAt() { return calculatedAt; }
        public void setCalculatedAt(long calculatedAt) { this.calculatedAt = calculatedAt; }
        public long getFreeCancelDeadlineAt() { return freeCancelDeadlineAt; }
        public void setFreeCancelDeadlineAt(long freeCancelDeadlineAt) { this.freeCancelDeadlineAt = freeCancelDeadlineAt; }
        public boolean isFreeCancel() { return freeCancel; }
        public void setFreeCancel(boolean freeCancel) { this.freeCancel = freeCancel; }
        public String getPenaltyType() { return penaltyType; }
        public void setPenaltyType(String penaltyType) { this.penaltyType = penaltyType; }
        public long getPenaltyMinor() { return penaltyMinor; }
        public void setPenaltyMinor(long penaltyMinor) { this.penaltyMinor = penaltyMinor; }
        public long getRefundCnyMinor() { return refundCnyMinor; }
        public void setRefundCnyMinor(long refundCnyMinor) { this.refundCnyMinor = refundCnyMinor; }
        public long getRefundDisplayMinor() { return refundDisplayMinor; }
        public void setRefundDisplayMinor(long refundDisplayMinor) { this.refundDisplayMinor = refundDisplayMinor; }
        public long getRefundPayMinor() { return refundPayMinor; }
        public void setRefundPayMinor(long refundPayMinor) { this.refundPayMinor = refundPayMinor; }
        public String getPayCurrency() { return payCurrency; }
        public void setPayCurrency(String payCurrency) { this.payCurrency = payCurrency; }
        public String getFxRateId() { return fxRateId; }
        public void setFxRateId(String fxRateId) { this.fxRateId = fxRateId; }
        public BigDecimal getRate() { return rate; }
        public void setRate(BigDecimal rate) { this.rate = rate; }
        public String getFxMode() { return fxMode; }
        public void setFxMode(String fxMode) { this.fxMode = fxMode; }
        public int getPolicyVersion() { return policyVersion; }
        public void setPolicyVersion(int policyVersion) { this.policyVersion = policyVersion; }
        public String getDeadlineRule() { return deadlineRule; }
        public void setDeadlineRule(String deadlineRule) { this.deadlineRule = deadlineRule; }
    }
}
