package com.assessment.urlshortener.link;

import com.assessment.urlshortener.analytics.AnalyticsService;
import com.assessment.urlshortener.analytics.LinkAnalytics;
import com.assessment.urlshortener.web.PublicUrl;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/links")
public class LinkController {

    private final LinkService links;
    private final AnalyticsService analytics;
    private final PublicUrl publicUrl;
    private final Clock clock;

    public LinkController(LinkService links, AnalyticsService analytics, PublicUrl publicUrl, Clock clock) {
        this.links = links;
        this.analytics = analytics;
        this.publicUrl = publicUrl;
        this.clock = clock;
    }

    @PostMapping
    public ResponseEntity<LinkDetail> create(@Valid @RequestBody CreateLinkRequest request) {
        ShortLink link = links.create(request.url(), request.customCode(), request.expiresAt(), publicUrl.base());
        return ResponseEntity.created(URI.create("/api/v1/links/" + link.getId())).body(detail(link, 0));
    }

    @GetMapping
    public LinkPage list(@RequestParam(defaultValue = "0") @Min(0) int page,
                         @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        Page<ShortLink> found = links.list(page, size);
        Map<Long, Long> clicks = analytics.clicksByLink(found.map(ShortLink::getId).getContent());
        Instant now = clock.instant();
        List<LinkSummary> items = found.map(link -> new LinkSummary(
                link.getId(), link.getCode(), publicUrl.shortUrl(link.getCode()), link.getCreatedAt(),
                link.getExpiresAt(), link.isExpired(now), clicks.getOrDefault(link.getId(), 0L),
                link.getVersion())).getContent();
        return new LinkPage(items, page, size, found.getTotalElements(), found.getTotalPages());
    }

    @GetMapping("/{id}")
    public LinkDetail view(@PathVariable long id) {
        return detail(links.get(id), analytics.clicks(id));
    }

    @PatchMapping("/{id}")
    public LinkDetail update(@PathVariable long id, @Valid @RequestBody LinkUpdate update) {
        return detail(links.update(id, update, publicUrl.base()), analytics.clicks(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        links.delete(id);
    }

    @GetMapping("/{id}/analytics")
    public LinkAnalytics analytics(@PathVariable long id,
                                   @RequestParam(defaultValue = "7") @Min(1) @Max(90) int days) {
        links.get(id);
        return analytics.report(id, days);
    }

    private LinkDetail detail(ShortLink link, long clicks) {
        return new LinkDetail(link.getId(), link.getCode(), publicUrl.shortUrl(link.getCode()),
                link.getOriginalUrl(), link.getCreatedAt(), link.getUpdatedAt(), link.getExpiresAt(),
                link.isExpired(clock.instant()), clicks, link.getVersion());
    }
}
