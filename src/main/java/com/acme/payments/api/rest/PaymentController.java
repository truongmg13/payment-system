package com.acme.payments.api.rest;

import com.acme.payments.application.command.CreatePaymentCommand;
import com.acme.payments.application.command.CreatePaymentResult;
import com.acme.payments.application.command.RefundPaymentCommand;
import com.acme.payments.application.command.RefundPaymentResult;
import com.acme.payments.application.service.*;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.PaymentStatus;
import com.acme.payments.domain.model.RefundStatus;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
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
    private final AuthorizePaymentService authorizePayment;
    private final CapturePaymentService capturePayment;
    private final VoidPaymentService voidPayment;
    private final RefundPaymentService refundPayment;

    PaymentController(CreatePaymentService createPayment, GetPaymentService getPayment, AuthorizePaymentService authorizePayment, CapturePaymentService capturePayment, VoidPaymentService voidPayment, RefundPaymentService refundPayment) {
        this.createPayment = createPayment;
        this.getPayment = getPayment;
        this.authorizePayment = authorizePayment;
        this.capturePayment = capturePayment;
        this.voidPayment = voidPayment;
        this.refundPayment = refundPayment;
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

    /**
     * 200 with the payment (AUTHORIZED or FAILED when the PSP declined), or 202 when the PSP
     * did not answer (PENDING_CONFIRMATION). Safe to repeat: it never authorizes twice.
     */
    @PostMapping("/{id}/authorize")
    ResponseEntity<PaymentResponse> authorize(
            @RequestHeader(MERCHANT_ID) String merchantId,
            @PathVariable String id) {
        Payment payment = authorizePayment.authorize(merchantId, PaymentId.of(id));
        HttpStatus status = payment.status() == PaymentStatus.PENDING_CONFIRMATION
                ? HttpStatus.ACCEPTED : HttpStatus.OK;
        return ResponseEntity.status(status).body(PaymentResponse.from(payment));
    }

    /** Safe to repeat: it never captures twice. 504 means "outcome unknown, retry" */
    @PostMapping("/{id}/capture")
    PaymentResponse capture(
            @RequestHeader(MERCHANT_ID) String merchantId,
            @PathVariable String id) {
        return PaymentResponse.from(capturePayment.capture(merchantId, PaymentId.of(id)));
    }

    /** Cancels an authorization. Safe to repeat. 504 means "outcome unknown, retry". */
    @PostMapping("/{id}/void")
    PaymentResponse voidPayment(@RequestHeader(MERCHANT_ID) String merchantId, @PathVariable String id) {
        return PaymentResponse.from(voidPayment.voidPayment(merchantId, PaymentId.of(id)));
    }

    /**
     * Refunds part or all of a captured payment; each refund has its own Idempotency-Key.
     * 201 for a new refund (SUCCEEDED, or FAILED when the PSP refused), 200 + Idempotent-Replayed: true
     * for a repeated key, 202 when the PSP did not answer: the refund is PENDING, its money is
     * reserved, and repeating the same request settles it.
     */
    @PostMapping("/{id}/refunds")
    ResponseEntity<RefundResponse> refund(
            @RequestHeader(MERCHANT_ID) String merchantId,
            @RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
            @PathVariable String id,
            @Valid @RequestBody CreateRefundRequest request) {

        RefundPaymentResult result = refundPayment.refund(new RefundPaymentCommand(
                merchantId, PaymentId.of(id), idempotencyKey, request.amountMinor()
        ));
        RefundResponse body = RefundResponse.from(result.payment(), result.refund());

        if (result.refund().status() == RefundStatus.PENDING) {
            return ResponseEntity.status(HttpStatus.ACCEPTED).body(body);
        }
        if (result.replayed()) {
            return ResponseEntity.ok().header(REPLAYED, "true").body(body);
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

}
