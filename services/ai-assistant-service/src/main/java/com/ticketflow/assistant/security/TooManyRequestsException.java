package com.ticketflow.assistant.security;

public class TooManyRequestsException extends RuntimeException {
    public TooManyRequestsException() {
        super("Trop de questions, réessayez dans une minute");
    }
}
