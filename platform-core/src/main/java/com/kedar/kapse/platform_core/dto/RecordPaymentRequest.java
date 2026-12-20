package com.kedar.kapse.platform_core.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * Body of PATCH /api/invoices/{id}/pay (business-service).
 *
 * A field that is LEFT OUT uses the default: amount = the full amount still due,
 * paymentMethod = CASH. A field SENT AS null is remembered as "sent", so the
 * controller can reject it with 400 — for money, a caller bug that sends null
 * must not silently record a full payment.
 */
@Getter
@NoArgsConstructor
public class RecordPaymentRequest {

    private BigDecimal amount;
    private String paymentMethod;

    @JsonIgnore private boolean amountSent;
    @JsonIgnore private boolean paymentMethodSent;

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
        this.amountSent = true;
    }

    public void setPaymentMethod(String paymentMethod) {
        this.paymentMethod = paymentMethod;
        this.paymentMethodSent = true;
    }
}
