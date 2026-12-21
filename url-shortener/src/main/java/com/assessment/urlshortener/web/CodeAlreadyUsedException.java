package com.assessment.urlshortener.web;

public class CodeAlreadyUsedException extends RuntimeException {

    public CodeAlreadyUsedException(String code) {
        super("The code \"" + code + "\" is already in use");
    }
}
