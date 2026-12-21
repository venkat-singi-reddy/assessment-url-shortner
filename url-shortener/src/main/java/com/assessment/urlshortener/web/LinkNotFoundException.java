package com.assessment.urlshortener.web;

public class LinkNotFoundException extends RuntimeException {

    public LinkNotFoundException() {
        super("Short link not found");
    }
}
