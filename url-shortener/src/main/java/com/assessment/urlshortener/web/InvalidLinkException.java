package com.assessment.urlshortener.web;

public class InvalidLinkException extends RuntimeException {

    private final String field;

    public InvalidLinkException(String field, String message) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }
}
