package com.assessment.urlshortener.web;

public class StaleLinkException extends RuntimeException {

    public StaleLinkException() {
        super("The link was changed by someone else. Reload it and try again");
    }
}
