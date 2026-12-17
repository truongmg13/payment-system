package com.acme.payments.api.rest;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.command.CreatePaymentResult;
import com.acme.payments.application.service.CreatePaymentService;
import com.acme.payments.application.service.GetPaymentService;
import com.acme.payments.domain.PaymentId;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.RequestEntity;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;

/**
 * The merchant is read from the X-Merchant-Id header for now; it will come from the
 * authenticated principle once security is added
 */
@RestController
@RequestMapping("/payments")
class PaymentController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    static final String MERCHANT_ID = "X-Merchant-Id";
    static final String REPLAYED = "Idempotent-Replayed";

    private final CreatePaymentService createPayment;
    private final GetPaymentService getPayment;

    PaymentController(CreatePaymentService createPayment, GetPaymentService getPayment) {
        this.createPayment = createPayment;
        this.getPayment = getPayment;
    }

    /** 201 for a new payment, 200 + Idempotent-Replayed: true when the key was already used. */
    @PostMapping
    ResponseEntity<PaymentResponse> create(
            @RequestHeader(MERCHANT_ID) String merchantId,
            @RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
            @Valid @RequestBody CreatePaymentRequest request) {

        CreatePaymentResult result = createPayment.create(new CreatePaymentCommand(
                merchantId, idempotencyKey, request.amountMinor(), request.currency()
        ));

        PaymentResponse body = PaymentResponse.from(result.payment());
        URI location = URI.create("/payments/" + body.id());

        if (result.replayed()) {
            return ResponseEntity.ok().header(REPLAYED, "true").location(location).body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED).location(location).body(body);
    }

    @GetMapping("/{id}")
    PaymentResponse get(
            @RequestHeader(MERCHANT_ID) String merchantId,
            @PathVariable String id) {
        return PaymentResponse.from(getPayment.get(merchantId, PaymentId.of(id)));
    }
}
