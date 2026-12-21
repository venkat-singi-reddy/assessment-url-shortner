package com.assessment.urlshortener.analytics;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "click_event")
public class ClickEvent {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long linkId;

    @Column(nullable = false)
    private Instant clickedAt;

    @Column(length = 255)
    private String referrerHost;

    protected ClickEvent() {
        // for JPA
    }

    public ClickEvent(Long linkId, Instant clickedAt, String referrerHost) {
        this.linkId = linkId;
        this.clickedAt = clickedAt;
        this.referrerHost = referrerHost;
    }

    public Instant getClickedAt() {
        return clickedAt;
    }

    public String getReferrerHost() {
        return referrerHost;
    }
}
