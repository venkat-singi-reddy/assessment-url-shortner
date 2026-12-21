package com.assessment.urlshortener.analytics;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {

    record LinkCount(Long linkId, long clicks) {
    }

    record DayCount(LocalDate day, long clicks) {
    }

    record ReferrerCount(String referrer, long clicks) {
    }

    long countByLinkId(Long linkId);

    @Query("""
            select new com.assessment.urlshortener.analytics.ClickEventRepository$LinkCount(c.linkId, count(c))
            from ClickEvent c where c.linkId in :linkIds group by c.linkId""")
    List<LinkCount> countByLink(Collection<Long> linkIds);

    @Query("""
            select new com.assessment.urlshortener.analytics.ClickEventRepository$DayCount(
                cast(c.clickedAt as LocalDate), count(c))
            from ClickEvent c where c.linkId = :linkId and c.clickedAt >= :from
            group by cast(c.clickedAt as LocalDate)""")
    List<DayCount> countByDay(Long linkId, Instant from);

    @Query("""
            select new com.assessment.urlshortener.analytics.ClickEventRepository$ReferrerCount(
                coalesce(c.referrerHost, 'direct'), count(c))
            from ClickEvent c where c.linkId = :linkId and c.clickedAt >= :from
            group by coalesce(c.referrerHost, 'direct') order by count(c) desc""")
    List<ReferrerCount> topReferrers(Long linkId, Instant from, Limit limit);
}
