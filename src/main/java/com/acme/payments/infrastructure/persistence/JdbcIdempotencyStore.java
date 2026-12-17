package com.acme.payments.infrastructure.persistence;

import com.acme.payments.application.exception.IdempotencyRecordAlreadyExistsException;
import com.acme.payments.application.port.IdempotencyRecord;
import com.acme.payments.application.port.IdempotencyStore;
import com.acme.payments.domain.PaymentId;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

/**
 * Plain SQL on purpose: the unique primary key (merchant_id, idempotency_key) is the
 * mechanism that guarantees "exactly one winner", so we want it explicit and visible.
 * Joins the caller's transaction.
 */
@Repository
class JdbcIdempotencyStore implements IdempotencyStore {

    private final JdbcClient jdbc;

    JdbcIdempotencyStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<IdempotencyRecord> find(String merchantId, String idempotencyKey) {
        return jdbc.sql("""
               SELECT merchant_id, idempotency_key, request_hash, payment_id, created_at
               FROM idempotency_key
               WHERE merchant_id = :merchantId AND idempotency_key = :key
               """)
                .param("merchantId", merchantId)
                .param("key", idempotencyKey)
                .query((rs, rowNum) -> new IdempotencyRecord(
                        rs.getString("merchant_id"),
                        rs.getString("idempotency_key"),
                        rs.getString("request_hash"),
                        new PaymentId(rs.getObject("payment_id", UUID.class)),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    @Override
    public void save(IdempotencyRecord record) {
        try {
            jdbc.sql("""
                    INSERT INTO idempotency_key
                        (merchant_id, idempotency_key, request_hash, payment_id, created_at)
                    VALUES (:merchantId, :key, :hash, :paymentId, :createdAt)
                    """)
                    .param("merchantId", record.merchantId())
                    .param("key", record.idempotencyKey())
                    .param("hash", record.requestHash())
                    .param("paymentId", record.paymentId().value())
                    .param("createdAt", record.createdAt().atOffset(ZoneOffset.UTC))
                    .update();
        } catch (DuplicateKeyException e) {
            throw new IdempotencyRecordAlreadyExistsException(record.merchantId(), record.idempotencyKey());
        }

    }
}
