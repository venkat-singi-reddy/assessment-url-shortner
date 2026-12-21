package com.assessment.urlshortener.link;

import com.assessment.urlshortener.web.InvalidLinkException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/** Decides which destinations and custom codes are acceptable. */
@Component
public class UrlPolicy {

    static final int MAX_LENGTH = 2048;
    private static final Set<String> SCHEMES = Set.of("http", "https");
    /** First path segments the application itself serves. */
    private static final Set<String> RESERVED_CODES =
            Set.of("api", "actuator", "error", "swagger-ui", "v3", "index", "favicon", "h2-console", "webjars");

    /**
     * @param ownBaseUrl public address of this service; links back to it could redirect in a loop
     * @return the trimmed URL
     */
    public String requireValidDestination(String url, String ownBaseUrl) {
        String candidate = url.strip();
        if (candidate.length() > MAX_LENGTH) {
            throw new InvalidLinkException("url", "must be at most " + MAX_LENGTH + " characters");
        }
        URI uri;
        try {
            uri = new URI(candidate);
        } catch (URISyntaxException e) {
            throw new InvalidLinkException("url", "is not a valid URL");
        }
        if (uri.getScheme() == null || !SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))) {
            throw new InvalidLinkException("url", "must start with http:// or https://");
        }
        if (uri.getHost() == null) {
            throw new InvalidLinkException("url", "must contain a valid host name");
        }
        if (uri.getUserInfo() != null) {
            // https://trusted.example@evil.example is a common phishing trick
            throw new InvalidLinkException("url", "must not contain a user name or password");
        }
        if (sameSite(uri, URI.create(ownBaseUrl))) {
            throw new InvalidLinkException("url", "must not point back to this service");
        }
        return candidate;
    }

    public void requireAllowedCode(String code) {
        if (RESERVED_CODES.contains(code.toLowerCase(Locale.ROOT))) {
            throw new InvalidLinkException("customCode", "is reserved");
        }
    }

    private static boolean sameSite(URI a, URI b) {
        return a.getHost().equalsIgnoreCase(b.getHost()) && port(a) == port(b);
    }

    private static int port(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }
}
