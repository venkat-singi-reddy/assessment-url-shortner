package com.assessment.urlshortener.analytics;

import com.assessment.urlshortener.analytics.ClickEventRepository.DayCount;
import com.assessment.urlshortener.analytics.ClickEventRepository.LinkCount;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class AnalyticsService {

    private static final int TOP_REFERRERS = 5;

    private final ClickEventRepository clicks;
    private final Clock clock;

    public AnalyticsService(ClickEventRepository clicks, Clock clock) {
        this.clicks = clicks;
        this.clock = clock;
    }

    public long clicks(long linkId) {
        return clicks.countByLinkId(linkId);
    }

    /** One query for a whole page of links. Links without clicks are absent from the result. */
    public Map<Long, Long> clicksByLink(Collection<Long> linkIds) {
        if (linkIds.isEmpty()) {
            return Map.of();
        }
        return clicks.countByLink(linkIds).stream()
                .collect(Collectors.toMap(LinkCount::linkId, LinkCount::clicks));
    }

    public LinkAnalytics report(long linkId, int days) {
        LocalDate first = LocalDate.now(clock.withZone(ZoneOffset.UTC)).minusDays(days - 1L);
        Instant from = first.atStartOfDay(ZoneOffset.UTC).toInstant();
        Map<LocalDate, Long> byDay = clicks.countByDay(linkId, from).stream()
                .collect(Collectors.toMap(DayCount::day, DayCount::clicks));
        List<LinkAnalytics.Day> series = first.datesUntil(first.plusDays(days))
                .map(date -> new LinkAnalytics.Day(date, byDay.getOrDefault(date, 0L)))
                .toList();
        List<LinkAnalytics.Referrer> referrers = clicks.topReferrers(linkId, from, Limit.of(TOP_REFERRERS)).stream()
                .map(r -> new LinkAnalytics.Referrer(r.referrer(), r.clicks()))
                .toList();
        return new LinkAnalytics(clicks(linkId), series, referrers);
    }
}
