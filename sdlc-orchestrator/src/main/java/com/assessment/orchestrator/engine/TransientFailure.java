package com.assessment.orchestrator.engine;

/** A failure that may go away by itself, such as a timeout. Only these are retried. */
public class TransientFailure extends RuntimeException {

    public TransientFailure(String message) {
        super(message);
    }

    public TransientFailure(String message, Throwable cause) {
        super(message, cause);
    }
}
