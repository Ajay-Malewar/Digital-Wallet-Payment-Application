package com.walletplatform.notification.exception;

/** The event can never be processed, however often we retry. It goes straight to the dead-letter topic. */
public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);   // never put the payload in here: the message is copied into dead-letter headers
    }
}