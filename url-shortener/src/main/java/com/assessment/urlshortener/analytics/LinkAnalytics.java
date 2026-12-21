package com.assessment.urlshortener.analytics;

import java.time.LocalDate;
import java.util.List;

/** Days are UTC calendar days, oldest first, with quiet days included as zero. */
public record LinkAnalytics(long totalClicks, List<Day> days, List<Referrer> topReferrers) {

    public record Day(LocalDate date, long clicks) {
    }

    public record Referrer(String host, long clicks) {
    }
}
