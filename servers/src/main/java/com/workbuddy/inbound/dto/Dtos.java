package com.workbuddy.inbound.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;

public final class Dtos {
    private Dtos() {}

    public record QuoteRequest(
            @NotBlank String hotelId,
            @NotBlank String roomTypeId,
            @NotNull Long checkInAt,
            @NotNull Long checkOutAt,
            @NotNull @Min(1) Integer guestCount,
            @NotBlank String displayCurrency
    ) {}

    public record CreateOrderRequest(
            @NotBlank String quoteId,
            @NotBlank String displayCurrency,
            @NotEmpty @Size(max = 20) @Valid List<GuestRequest> guests,
            @Valid Contact contact,
            @Valid TermsAccept termsAccepted
    ) {}

    /** 入住人字段由领域层校验：契约要求统一返回 GUEST_DOC_INVALID + guestIndex/field，故不在此用 Bean Validation。 */
    public record GuestRequest(
            String givenName,
            String surname,
            String docType,
            String docNo,
            String nationality,
            String issuingCountry,
            Long docExpireAt,
            Boolean isPrimary
    ) {}

    public record Contact(String email, String phoneIntl) {}

    public record TermsAccept(@NotBlank String version, @NotBlank String lang) {}

    public record CancelRequest(
            @NotBlank String cancelReasonCode,
            @Valid MoneyRequest expectedPenalty,
            @Valid TermsAccept termsAccepted
    ) {}

    public record MoneyRequest(@NotNull Long amount, @NotBlank String currency) {}

    public record PayCallbackRequest(
            @NotBlank String payNo,
            @NotBlank String orderNo,
            @NotNull Long payAmount,
            @NotBlank String currency,
            @NotNull Long paidAt,
            @NotBlank String sign
    ) {}
}
