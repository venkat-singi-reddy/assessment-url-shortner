package com.assessment.urlshortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.assessment.urlshortener.web.CodeAlreadyUsedException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class LinkServiceTest {

    private final ShortLinkRepository links = mock();
    private final CodeGenerator codes = mock();
    private final Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
    private final LinkService service = new LinkService(links, codes, new UrlPolicy(), clock);

    @Test
    void retriesWithANewCodeAfterACollision() {
        when(codes.next()).thenReturn("taken01", "free001");
        when(links.saveAndFlush(any()))
                .thenThrow(new DataIntegrityViolationException("duplicate"))
                .thenAnswer(call -> call.getArgument(0));

        ShortLink link = service.create("https://example.com", null, null, "https://sho.rt");

        assertThat(link.getCode()).isEqualTo("free001");
    }

    @Test
    void givesUpAfterABoundedNumberOfCollisions() {
        when(codes.next()).thenReturn("taken01");
        when(links.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> service.create("https://example.com", null, null, "https://sho.rt"))
                .isInstanceOf(IllegalStateException.class);
        verify(links, times(LinkService.MAX_CODE_ATTEMPTS)).saveAndFlush(any());
    }

    @Test
    void doesNotReplaceATakenCustomCode() {
        when(links.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("duplicate"));

        assertThatThrownBy(() -> service.create("https://example.com", "launch", null, "https://sho.rt"))
                .isInstanceOf(CodeAlreadyUsedException.class);
        verify(links, times(1)).saveAndFlush(any());
    }

    @Test
    void aLinkExpiresExactlyAtItsExpiryTime() {
        Instant expiry = Instant.parse("2026-01-02T00:00:00Z");
        ShortLink link = new ShortLink("abcd123", "https://example.com", expiry, clock.instant());

        assertThat(link.isExpired(expiry.minusMillis(1))).isFalse();
        assertThat(link.isExpired(expiry)).isTrue();
    }
}
