package com.assessment.urlshortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.assessment.urlshortener.web.InvalidLinkException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class UrlPolicyTest {

    private static final String OWN = "https://sho.rt";
    private final UrlPolicy policy = new UrlPolicy();

    @ParameterizedTest
    @ValueSource(strings = {
            "https://example.com",
            "http://example.com:8081/path?q=1&r=a%20b#top",
            "HTTPS://EXAMPLE.COM/x",
            "https://sho.rt:8443/other-service",
            "https://not-sho.rt/x"})
    void acceptsWebAddresses(String url) {
        assertThat(policy.requireValidDestination(url, OWN)).isEqualTo(url);
    }

    @Test
    void trimsSurroundingSpace() {
        assertThat(policy.requireValidDestination("  https://example.com \n", OWN)).isEqualTo("https://example.com");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            javascript:alert(1)             | must start with http
            data:text/html,hi               | must start with http
            ftp://example.com/file          | must start with http
            example.com                     | must start with http
            https:///no-host                | valid host
            https://bad host/               | not a valid URL
            https://bank.example@evil.test/ | user name
            https://sho.rt/abc              | back to this service
            https://SHO.RT:443/abc          | back to this service
            """)
    void rejectsUnsafeOrBrokenAddresses(String url, String reason) {
        assertThatThrownBy(() -> policy.requireValidDestination(url, OWN))
                .isInstanceOf(InvalidLinkException.class)
                .hasMessageContaining(reason);
    }

    @Test
    void limitsLengthToWhatTheColumnHolds() {
        String prefix = "https://example.com/";
        String longest = prefix + "a".repeat(UrlPolicy.MAX_LENGTH - prefix.length());

        assertThatCode(() -> policy.requireValidDestination(longest, OWN)).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.requireValidDestination(longest + "a", OWN))
                .hasMessageContaining("at most 2048");
    }

    @Test
    void reservesTheApplicationsOwnPaths() {
        assertThatThrownBy(() -> policy.requireAllowedCode("Actuator")).hasMessageContaining("reserved");
        assertThatCode(() -> policy.requireAllowedCode("launch")).doesNotThrowAnyException();
    }
}
