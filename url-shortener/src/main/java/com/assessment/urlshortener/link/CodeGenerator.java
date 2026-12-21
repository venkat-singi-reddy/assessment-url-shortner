package com.assessment.urlshortener.link;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * Random base62 codes. They are not sequential, so one short link does not reveal the next.
 */
@Component
public class CodeGenerator {

    static final int LENGTH = 7;
    private static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private final SecureRandom random = new SecureRandom();

    public String next() {
        StringBuilder code = new StringBuilder(LENGTH);
        for (int i = 0; i < LENGTH; i++) {
            code.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
