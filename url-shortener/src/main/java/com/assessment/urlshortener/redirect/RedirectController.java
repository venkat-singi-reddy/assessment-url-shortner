package com.assessment.urlshortener.redirect;

import com.assessment.urlshortener.analytics.ClickRecorder;
import com.assessment.urlshortener.link.LinkService;
import com.assessment.urlshortener.link.ShortLink;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RedirectController {

    private final LinkService links;
    private final ClickRecorder clicks;

    public RedirectController(LinkService links, ClickRecorder clicks) {
        this.links = links;
        this.clicks = clicks;
    }

    /**
     * 302 and no-store rather than 301: browsers cache a permanent redirect, which would hide later
     * edits, deletions and clicks.
     */
    @Operation(summary = "Follow a short link")
    @GetMapping("/{code:[A-Za-z0-9_-]{4,32}}")
    public ResponseEntity<Void> follow(@PathVariable String code, HttpServletRequest request) {
        ShortLink link = links.resolve(code);
        if ("GET".equals(request.getMethod())) {
            clicks.record(link.getId(), request.getHeader(HttpHeaders.REFERER));
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(link.getOriginalUrl()))
                .cacheControl(CacheControl.noStore())
                .build();
    }
}
