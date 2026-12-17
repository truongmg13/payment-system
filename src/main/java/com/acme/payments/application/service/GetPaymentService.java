package com.acme.payments.application.service;

import com.acme.payments.application.exception.PaymentNotFoundException;
import com.acme.payments.domain.PaymentId;
import com.acme.payments.domain.model.Payment;
import com.acme.payments.domain.model.port.PaymentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GetPaymentService {

    private final PaymentRepository payments;

    public GetPaymentService(PaymentRepository payments) {
        this.payments = payments;
    }

    /** A payment of another merchant is reported as not found, not as forbidden. */
    @Transactional(readOnly = true)
    public Payment get(String merchantId, PaymentId id) {
        return payments.findById(id)
                .filter(p -> p.merchantId().equals(merchantId))
                .orElseThrow(() -> new PaymentNotFoundException(id));
    }
}
