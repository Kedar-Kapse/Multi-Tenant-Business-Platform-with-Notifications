package com.kedar.kapse.business_service.controller;

import com.kedar.kapse.business_service.entity.Invoice;
import com.kedar.kapse.business_service.repository.InvoiceRepository;
import com.kedar.kapse.business_service.service.NotificationPublisher;
import com.kedar.kapse.platform_core.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * PATCH /api/invoices/{id}/pay — issue #6.
 * The repository is mocked; the real GlobalExceptionHandler turns exceptions into HTTP statuses.
 * Money rule: every rejected request must also leave the invoice unsaved.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InvoiceControllerTest {

    @Mock private InvoiceRepository repo;
    @Mock private NotificationPublisher notifications;

    private final UUID id = UUID.randomUUID();
    private Invoice invoice;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        invoice = Invoice.builder()
                .id(id)
                .invoiceNumber("INV-2026-TEST0001")
                .patientId("test-patient-1")
                .patientName("Test Patient")
                .amount(new BigDecimal("1000.00"))
                .build();
        when(repo.findById(id)).thenReturn(Optional.of(invoice));
        when(repo.save(any(Invoice.class))).thenAnswer(call -> call.getArgument(0));
        mockMvc = MockMvcBuilders
                .standaloneSetup(new InvoiceController(repo, notifications))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private ResultActions pay(String json) throws Exception {
        MockHttpServletRequestBuilder request = patch("/api/invoices/" + id + "/pay");
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    private Invoice savedInvoice() {
        ArgumentCaptor<Invoice> captor = ArgumentCaptor.forClass(Invoice.class);
        verify(repo).save(captor.capture());
        return captor.getValue();
    }

    // ---------- unchanged behaviour (characterization) ----------

    @Test
    void noBody_paysTheFullDueAmount_withCash() throws Exception {
        pay(null).andExpect(status().isOk());

        Invoice saved = savedInvoice();
        assertThat(saved.getPaidAmount()).isEqualByComparingTo("1000.00");
        assertThat(saved.getPaymentMethod()).isEqualTo("CASH");
        assertThat(saved.getStatus()).isEqualTo("PAID");
        assertThat(saved.getPaidDate()).isEqualTo(LocalDate.now());
    }

    @Test
    void emptyJson_paysTheFullDueAmount_withCash() throws Exception {
        pay("{}").andExpect(status().isOk());

        Invoice saved = savedInvoice();
        assertThat(saved.getPaidAmount()).isEqualByComparingTo("1000.00");
        assertThat(saved.getPaymentMethod()).isEqualTo("CASH");
        assertThat(saved.getStatus()).isEqualTo("PAID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"500\"", "500"})
    void partialAmount_asTextOrNumber_marksPartiallyPaid(String amount) throws Exception {
        pay("{\"amount\": " + amount + ", \"paymentMethod\": \"upi\"}").andExpect(status().isOk());

        Invoice saved = savedInvoice();
        assertThat(saved.getPaidAmount()).isEqualByComparingTo("500");
        assertThat(saved.getPaymentMethod()).isEqualTo("UPI");
        assertThat(saved.getStatus()).isEqualTo("PARTIALLY_PAID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5", "1000.01"})
    void amountZeroNegativeOrMoreThanDue_returns400_andSavesNothing(String amount) throws Exception {
        pay("{\"amount\": \"" + amount + "\"}").andExpect(status().isBadRequest());

        verify(repo, never()).save(any());
    }

    @Test
    void unknownPaymentMethod_returns400_andSavesNothing() throws Exception {
        pay("{\"paymentMethod\": \"BITCOIN\"}").andExpect(status().isBadRequest());

        verify(repo, never()).save(any());
    }

    @Test
    void alreadyPaidInvoice_returns422_andSavesNothing() throws Exception {
        invoice.setStatus("PAID");

        pay("{}").andExpect(status().isUnprocessableEntity());

        verify(repo, never()).save(any());
    }

    // ---------- issue #6: bad input must be 400, and nothing is saved ----------

    @Test
    void amountSentAsNull_returns400_andSavesNothing() throws Exception {
        pay("{\"amount\": null}").andExpect(status().isBadRequest());

        verify(repo, never()).save(any());
    }

    @Test
    void paymentMethodSentAsNull_returns400_andSavesNothing() throws Exception {
        pay("{\"paymentMethod\": null}").andExpect(status().isBadRequest());

        verify(repo, never()).save(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"abc\"", "\"\""})
    void amountNotANumber_returns400_andSavesNothing(String amount) throws Exception {
        pay("{\"amount\": " + amount + "}").andExpect(status().isBadRequest());

        verify(repo, never()).save(any());
    }
}
