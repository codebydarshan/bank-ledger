package com.bankledger.payment;

import com.bankledger.platform.ApiException;

/**
 * Either a movement or a refusal. A refusal is returned instead of thrown, because throwing
 * would roll back the transaction and lose the saved key.
 */
record PaymentReply(MovementResponse movement, ApiException refusal, boolean replayed) {

    MovementResponse movementOrThrow() {
        if (refusal != null) {
            throw refusal;
        }
        return movement;
    }
}
