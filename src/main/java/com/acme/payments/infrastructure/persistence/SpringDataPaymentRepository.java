package com.acme.payments.infrastructure.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

interface SpringDataPaymentRepository extends JpaRepository<PaymentJpaEntity, UUID> {

    @Query("""
        select p from PaymentJpaEntity p join p.refunds r
        where r.merchantId = :merchantId and r.idempotencyKey = :key
        """)
    Optional<PaymentJpaEntity> findByRefundKey(@Param("merchantId") String merchantId, @Param("key") String key);

}
