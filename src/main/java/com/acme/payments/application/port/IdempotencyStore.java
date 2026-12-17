package com.acme.payments.application.port;

import java.util.Optional;

/** Outbound port: remembers which payment an Idempotency-key produced */
public interface IdempotencyStore {

    Optional<IdempotencyRecord> find(String merchantId, String idempotencyKey);

    /**
     * Stores the record. The (merchant, key) pair is unique in the database, so when two
     * requests race, exactly one insert wins and the other fails.
     *
     * @throws com.acme.payments.application.exception.IdempotencyRecordAlreadyExistsException
     * if the pair is already stored
     */
    void save(IdempotencyRecord record);

}
