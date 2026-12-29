package com.acme.payments.api.rest;

import com.acme.payments.application.exception.IdempotencyKeyReusedException;
import com.acme.payments.application.exception.PaymentNotFoundException;
import com.acme.payments.application.exception.PspRejectedException;
import com.acme.payments.application.exception.PspUnavailableException;
import com.acme.payments.domain.exception.ConcurrentPaymentModificationException;
import com.acme.payments.domain.exception.InvalidPaymentStateException;
import com.acme.payments.domain.exception.InvalidRefundStateException;
import com.acme.payments.domain.exception.RefundExceedsRefundableAmountException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps exceptions to RFC 9457 problem details. Spring's base class already covers malformed
 * bodies, bean-validation failures and missing headers (all 400)
 */
@RestControllerAdvice
class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    ProblemDetail keyReused(IdempotencyKeyReusedException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Idempotency key reused", e.getMessage());
    }

    @ExceptionHandler(PaymentNotFoundException.class)
    ProblemDetail notFound(PaymentNotFoundException e) {
        return problem(HttpStatus.NOT_FOUND, "Payment not found", e.getMessage());
    }

    /** The title names the operation: "Capture rejected", "Void rejected" */
    @ExceptionHandler(PspRejectedException.class)
    ProblemDetail pspRejected(PspRejectedException e) {
        String operation = e.operation().substring(0, 1).toUpperCase() + e.operation().substring(1);
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, operation + " rejected", e.getMessage());
    }

    @ExceptionHandler(RefundExceedsRefundableAmountException.class)
    ProblemDetail refundTooLarge(RefundExceedsRefundableAmountException e) {
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "Refund exceeds refundable amount", e.getMessage());
    }

    @ExceptionHandler(PspUnavailableException.class)
    ProblemDetail pspUnavailable(PspUnavailableException e) {
        return problem(HttpStatus.GATEWAY_TIMEOUT, "PSP did not answer", e.getMessage());
    }

    @ExceptionHandler({InvalidPaymentStateException.class, InvalidRefundStateException.class, ConcurrentPaymentModificationException.class})
    ProblemDetail conflict(RuntimeException e) {
        return problem(HttpStatus.CONFLICT, "Payment state conflict", e.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ProblemDetail badRequest(IllegalArgumentException e) {
        return problem(HttpStatus.BAD_REQUEST, "Invalid request", e.getMessage());
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }

}
