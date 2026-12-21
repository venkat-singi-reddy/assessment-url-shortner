package com.assessment.urlshortener.web;

public class LinkExpiredException extends RuntimeException {

    public LinkExpiredException() {
        super("Short link has expired");
    }
}
