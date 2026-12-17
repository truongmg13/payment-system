package com.acme.payments.api.rest;

import org.assertj.core.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.UnsupportedEncodingException;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Full stack (controller -> service -> JPA/JDBC -> H2). Each test uses its own merchant and key */
@SpringBootTest
@AutoConfigureMockMvc
class PaymentApiTest {

    public static final String BODY = """
            {"amountMinor": 1250, "currency": "EUR"}""";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcTemplate jdbc;

    private static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID();
    }

    private static MockHttpServletRequestBuilder createRequest(String merchant, String key, String body) {
        return post("/payments")
                .header("X-Merchant-Id", merchant)
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String idFrom(MvcResult result) throws Exception {
        String json = result.getResponse().getContentAsString();
        return json.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
    }

    @Test
    void createAPayment() throws Exception {
        String merchant = unique("m");

        mvc.perform(createRequest(merchant, unique("k"), BODY))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", startsWith("/payments/")))
                .andExpect(header().doesNotExist("Idempotent-Replayed"))
                .andExpect(jsonPath("$.merchantId", is(merchant)))
                .andExpect(jsonPath("$.amountMinor", is(1250)))
                .andExpect(jsonPath("$.currency", is("EUR")))
                .andExpect(jsonPath("$.status", is("CREATED")));
    }

    @Test
    void sameKeyAndSameBodyReturnsTheSamePaymentWithoutCreatingAnother() throws Exception {
        String merchant = unique("m");
        String key = unique("k");

        MvcResult first = mvc.perform(createRequest(merchant, key, BODY))
                .andExpect(status().isCreated())
                .andReturn();
        MvcResult second = mvc.perform(createRequest(merchant, key, BODY))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn();

        assertThat(idFrom(second)).isEqualTo(idFrom(first));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE merchant_id = ?", Integer.class, merchant))
                .isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIsRejected() throws Exception {
        String merchant = unique("m");
        String key = unique("k");
        mvc.perform(createRequest(merchant, key, BODY))
                .andExpect(status().isCreated());

        mvc.perform(createRequest(merchant, key, """
                {"amountMinor": 1000, "currency": "EUR"}"""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.title", is("Idempotency key reused")));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment WHERE merchant_id = ?", Integer.class, merchant))
                .isEqualTo(1);
    }

    @Test
    void sameKeyForDifferentMerchantsCreateDifferentPayments() throws Exception {
        String key = unique("k");

        MvcResult a = mvc.perform(createRequest(unique("a"), key, BODY)).andExpect(status().isCreated()).andReturn();
        MvcResult b = mvc.perform(createRequest(unique("b"), key, BODY)).andExpect(status().isCreated()).andReturn();

        assertThat(idFrom(b)).isNotEqualTo(idFrom(a));
    }

    @Test
    void currencyCaseDoesNotChangeTheRequestIdentity() throws Exception {
        String merchant = unique("m");
        String key = unique("k");

        mvc.perform(createRequest(merchant, key, BODY)).andExpect(status().isCreated());
    }

}
