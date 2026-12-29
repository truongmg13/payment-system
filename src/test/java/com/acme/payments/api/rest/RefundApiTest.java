package com.acme.payments.api.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Refunds through HTTP against the fake PSP. The amount of the REFUND selects the PSP scenario:
 * 403 rejected, 504 first response lost, anything else succeeds.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RefundApiTest {

    public static final long PAYMENT_AMOUNT = 10_000;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private final String merchant = "m-" + UUID.randomUUID();
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final String MERCHANT_ID = "X-Merchant-Id";
    private static final String REPLAYED = "Idempotent-Replayed";

    /** Creates, authorizes and captures a payment of 10 000 (100.00 EUR) */
    private String capturedPayment() throws Exception {
        String json = mvc.perform(post("/payments")
                        .header(MERCHANT_ID, merchant)
                        .header(IDEMPOTENCY_KEY, "k-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\": %d, \"currency\": \"EUR\"}".formatted(PAYMENT_AMOUNT)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = json.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
        mvc.perform(post("/payments/" + id + "/authorize").header(MERCHANT_ID, merchant))
                .andExpect(status().isOk());
        mvc.perform(post("/payments/" + id + "/capture").header(MERCHANT_ID, merchant))
                .andExpect(status().isOk());
        return id;
    }

    private ResultActions refund(String paymentId, String key, long amountMinor) throws Exception {
        return mvc.perform(post("/payments/" + paymentId + "/refunds")
                .header(MERCHANT_ID, merchant)
                .header(IDEMPOTENCY_KEY, key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountMinor\": %d}".formatted(amountMinor)));
    }

    private ResultActions fetch(String paymentId) throws Exception {
        return mvc.perform(get("/payments/" + paymentId).header(MERCHANT_ID, merchant));
    }

    private static String refundIdOf(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString()
                .replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    private static String key() {
        return "r-" + UUID.randomUUID();
    }

    @Test
    void refundsPartiallyAndThenTheRest() throws Exception {
        String id = capturedPayment();

        refund(id, key(), 2_500)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("SUCCEEDED")))
                .andExpect(jsonPath("$.amountMinor", is(2_500)))
                .andExpect(jsonPath("$.paymentStatus", is("PARTIALLY_REFUNDED")))
                .andExpect(jsonPath("$.refundedMinor", is(2_500)));

        refund(id, key(), 7_500)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus", is("REFUNDED")))
                .andExpect(jsonPath("$.refundedMinor", is(10_000)));

        fetch(id)
                .andExpect(jsonPath("$.status", is("REFUNDED")))
                .andExpect(jsonPath("$.refundedMinor", is(10_000)))
                .andExpect(jsonPath("$.refunds", hasSize(2)))
                .andExpect(jsonPath("$.refunds[0].amountMinor", is(2_500)))
                .andExpect(jsonPath("$.refunds[1].amountMinor", is(7_500)));
    }

    @Test
    void repeatingTheSameRequestReturnsTheSameRefundWithoutRefundingAgain() throws Exception {
        String id = capturedPayment();
        String key = key();
        String first = refundIdOf(refund(id, key, 3_000).andExpect(status().isCreated()));

        ResultActions second = refund(id, key, 3_000)
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"))
                .andExpect(jsonPath("$.refundedMinor", is(3_000)));

        assertThat(refundIdOf(second)).isEqualTo(first);
        fetch(id).andExpect(jsonPath("$.refunds", hasSize(1)));
    }

    @Test
    void theSameKeyWithAnotherAmountOrAnotherPaymentIsRejected() throws Exception {
        String id = capturedPayment();
        String other = capturedPayment();
        String key = key();
        refund(id, key, 1_000).andExpect(status().isCreated());

        refund(id, key, 2_000)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title", is("Idempotency key reused")));
        refund(other, key, 1_000)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title", is("Idempotency key reused")));

        fetch(id).andExpect(jsonPath("$.refundedMinor", is(1_000)));
        fetch(other).andExpect(jsonPath("$.refundedMinor", is(0)));
    }

    @Test
    void cannotRefundMoreThanWasCaptured() throws Exception {
        String id = capturedPayment();
        refund(id, key(), 9_000).andExpect(status().isCreated());

        refund(id, key(), 1_001)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title", is("Refund exceeds refundable amount")));

        refund(id, key(), 1_000).andExpect(status().isCreated());
    }

    @Test
    void cannotRefundAPaymentThatIsNotCaptured() throws Exception {
        String json = mvc.perform(post("/payments")
                        .header(MERCHANT_ID, merchant)
                        .header(IDEMPOTENCY_KEY, key())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\": %d, \"currency\": \"EUR\"}".formatted(PAYMENT_AMOUNT)))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String id = json.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");

        refund(id, key(), 1_000).andExpect(status().isConflict());
    }

    @Test
    void aRefundTheProviderRejectsIsFailedAndFreesTheMoney() throws Exception {
        String id = capturedPayment();

        refund(id, key(), 403)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", is("FAILED")))
                .andExpect(jsonPath("$.failureReason", is("refund_not_allowed")))
                .andExpect(jsonPath("$.refundedMinor", is(0)))
                .andExpect(jsonPath("$.paymentStatus", is("CAPTURED")));

        refund(id, key(), PAYMENT_AMOUNT) // the whole amount is available again
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.paymentStatus", is("REFUNDED")));
    }

    @Test
    void anUnansweredRefundStaysPendingKeepsItsMoneyReservedAndIsSettledByRepeatingTheRequest() throws Exception {
        String id = capturedPayment();
        String key = key();

        refund(id, key, 504)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("PENDING")))
                .andExpect(jsonPath("$.paymentStatus", is("CAPTURED")))
                .andExpect(jsonPath("$.refundedMinor", is(0)));
        fetch(id).andExpect(jsonPath("$.refunds[0].status", is("PENDING")));

        // The 504 is reserved: only 9_496 is left to refund
        refund(id, key, 9_497)
                .andExpect(status().isUnprocessableContent());

        refund(id, key, 504) // same request again: the PSP confirms what it already did
                .andExpect(status().isOk())
                .andExpect(header().string(REPLAYED, "true"))
                .andExpect(jsonPath("$.status", is("SUCCEEDED")))
                .andExpect(jsonPath("$.paymentStatus", is("PARTIALLY_REFUNDED")))
                .andExpect(jsonPath("$.refundedMinor", is(504)));

    }

    @Test
    void anotherMerchantCannotRefund() throws Exception {
        String id = capturedPayment();

        mvc.perform(post("/payments/" + id + "/refunds")
                    .header(MERCHANT_ID, "someone-else")
                    .header(IDEMPOTENCY_KEY, key())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"amountMinor\": 100}"))
                .andExpect(status().isNotFound());

        fetch(id).andExpect(jsonPath("$.refunds", hasSize(0)));
    }

    @Test
    void rejectsBadRequests() throws Exception {
        String id = capturedPayment();

        mvc.perform(post("/payments/" + id + "/refunds")
                        .header(MERCHANT_ID, "someone-else")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\": 100}"))
                .andExpect(status().isBadRequest());

        refund(id, key(), 0).andExpect(status().isBadRequest());
        refund(id, key(), -5).andExpect(status().isBadRequest());
        refund("not-a-uuid", key(), 100).andExpect(status().isBadRequest());
        fetch(id).andExpect(jsonPath("$.refunds", hasSize(0)));
    }

    @Test
    void aFreshPaymentShowNoRefunds() throws Exception {
        String id = capturedPayment();

        fetch(id)
                .andExpect(jsonPath("$.refundedMinor", is(0)))
                .andExpect(jsonPath("$.pspReference", notNullValue()))
                .andExpect(jsonPath("$.failureReason", nullValue()))
                .andExpect(jsonPath("$.refunds", hasSize(0)));

    }

}
