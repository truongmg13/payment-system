package com.acme.payments.api.rest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Authorize / capture through HTTP against the fake PSP. The amount selects the PSP scenario
 * (see FakePaymentGateway): 666 declined, 408 authorization timeout, 403 capture rejected,
 * 504 capture timeout, anything else succeeds.
 */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentLifecycleApiTest {

    @Autowired
    MockMvc mvc;

    private final String merchant = "m-" + UUID.randomUUID();

    private String createPayment(long amountMinor) throws Exception {
        String json = mvc.perform(post("/payments")
                        .header("X-Merchant-Id", merchant)
                        .header("Idempotency-Key", "k-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountMinor\": %d, \"currency\": \"EUR\"}".formatted(amountMinor)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    private ResultActions authorize(String id) throws Exception {
        return mvc.perform(post("/payments/" + id + "/authorize").header("X-Merchant-Id", merchant));
    }

    private ResultActions capture(String id) throws Exception {
        return mvc.perform(post("/payments/" + id + "/capture").header("X-Merchant-Id", merchant));
    }

    private ResultActions fetch(String id) throws Exception {
        return mvc.perform(get("/payments/" + id).header("X-Merchant-Id", merchant));
    }

    private String pspReferenceOf(String id) throws Exception {
        String json = fetch(id).andReturn().getResponse().getContentAsString();
        return json.replaceAll(".*\"pspReference\":\"([^\"]+)\".*", "$1");
    }

    // ---- authorize -------

    @Test
    void authorizesAPayment() throws Exception {
        String id = createPayment(1250);

        authorize(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("AUTHORIZED")))
                .andExpect(jsonPath("$.pspReference", notNullValue()));
    }

    @Test
    void authorizingTwiceReturnsTheSameAuthorization() throws Exception {
        String id = createPayment(1250);
        authorize(id).andExpect(status().isOk());
        String reference = pspReferenceOf(id);

        authorize(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("AUTHORIZED")))
                .andExpect(jsonPath("$.pspReference", is(reference)));
    }

    @Test
    void declinedAuthorizationMarksThePaymentFailed() throws Exception {
        String id = createPayment(666);

        authorize(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("FAILED")))
                .andExpect(jsonPath("$.failureReason", is("card_declined")))
                .andExpect(jsonPath("$.pspReference", nullValue()));

        authorize(id).andExpect(status().isConflict()); // a failed payment cannot be authorized later
    }

    @Test
    void unknownPspOutcomeKeepsThePaymentPendingAndRetryResolvesIt() throws Exception {
        String id = createPayment(408);
        authorize(id)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status", is("PENDING_CONFIRMATION")));
        fetch(id).andExpect(jsonPath("$.status", is("PENDING_CONFIRMATION")));

        // The PSP did authorize the first time and now answers with that same result
        authorize(id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("AUTHORIZED")))
                .andExpect(jsonPath("$.pspReference", notNullValue()));
    }

    @Test
    void pendingPaymentCannotBeCapturedBeforeItIsConfirmed() throws Exception {
        String id = createPayment(408);
        authorize(id).andExpect(status().isAccepted());

        capture(id).andExpect(status().isConflict());
    }

    @Test
    void anotherMerchantCannotAuthorizeOrCapture() throws Exception {
        String id = createPayment(1250);

        mvc.perform(post("/payments/" + id + "/authorize").header("X-Merchant-Id", "someone-else"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/payments/" + id + "/capture").header("X-Merchant-Id", "someone-else"))
                .andExpect(status().isNotFound());
        fetch(id).andExpect(jsonPath("$.status", is("CREATED")));
    }

    // ---- capture -----------

    @Test
    void capturesAnAuthorizedPaymentAndRepeatingItIsHarmless() throws Exception {
        String id = createPayment(1250);
        authorize(id).andExpect(status().isOk());

        capture(id).andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CAPTURED")));
        capture(id).andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CAPTURED")));
    }

    @Test
    void cannotCaptureAPaymentThatWasNeverAuthorized() throws Exception {
        String id = createPayment(1250);

        capture(id).andExpect(status().isConflict());
        fetch(id).andExpect(jsonPath("$.status", is("CREATED")));
    }

    @Test
    void rejectedCaptureLeavesThePaymentAuthorized() throws  Exception {
        String id = createPayment(403);
        authorize(id).andExpect(status().isOk());

        capture(id).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title", is("Capture rejected")));
        fetch(id).andExpect(jsonPath("$.status", is("AUTHORIZED")));
    }

    @Test
    void captureTimeoutLeavesThePaymentAuthorizedAndARetryCompletesit() throws Exception {
        String id = createPayment(504);
        authorize(id).andExpect(status().isOk());

        capture(id).andExpect(status().isGatewayTimeout());
        fetch(id).andExpect(jsonPath("$.status", is("AUTHORIZED")));

        capture(id).andExpect(status().isOk()).andExpect(jsonPath("$.status", is("CAPTURED")));
        assertThat(pspReferenceOf(id)).isNotBlank();
    }
}
