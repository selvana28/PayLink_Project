package com.paylnk.paylink.service.payment;

/** Outcome of a transactional step that may find the payment already moved on. */
public enum TxResult {
    /** The change was made. */
    APPLIED,
    /** The payment was not in an acceptable status; nothing changed (an audit row was written). */
    IGNORED
}
