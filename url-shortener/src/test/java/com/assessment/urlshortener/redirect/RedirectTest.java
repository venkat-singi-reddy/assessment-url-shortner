package com.assessment.urlshortener.redirect;

import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.assessment.urlshortener.ApiTest;
import com.assessment.urlshortener.analytics.ClickEventRepository;
import com.assessment.urlshortener.link.ShortLink;
import com.assessment.urlshortener.link.ShortLinkRepository;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

@ApiTest
class RedirectTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ShortLinkRepository links;
    @Autowired
    ClickEventRepository clicks;

    @BeforeEach
    void clean() {
        links.deleteAll();
    }

    @Test
    void redirectsWithoutLettingBrowsersCacheTheAnswer() throws Exception {
        saved("https://example.com/a?b=c#d", null);

        mvc.perform(get("/abc1234"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://example.com/a?b=c#d"))
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void codesAreCaseSensitive() throws Exception {
        saved("https://example.com", null);

        mvc.perform(get("/ABC1234")).andExpect(status().isNotFound());
    }

    @Test
    void anExpiredLinkIsGone() throws Exception {
        saved("https://example.com", Instant.now().minusSeconds(1));

        mvc.perform(get("/abc1234")).andExpect(status().isGone()).andExpect(header().doesNotExist("Location"));
    }

    @Test
    void countsVisitsButNotHeadRequests() throws Exception {
        ShortLink link = saved("https://example.com", null);

        mvc.perform(head("/abc1234")).andExpect(status().isFound());
        mvc.perform(get("/abc1234").header("Referer", "https://News.example/story?user=1"));
        mvc.perform(get("/abc1234"));

        await().atMost(Duration.ofSeconds(5)).until(() -> clicks.countByLinkId(link.getId()) >= 2);
        mvc.perform(get("/api/v1/links/{id}/analytics", link.getId()))
                .andExpect(jsonPath("$.totalClicks").value(2))
                .andExpect(jsonPath("$.days.length()").value(7))
                .andExpect(jsonPath("$.days[6].clicks").value(2))
                .andExpect(jsonPath("$.topReferrers[?(@.host == 'news.example')].clicks").value(1))
                .andExpect(jsonPath("$.topReferrers[?(@.host == 'direct')].clicks").value(1));
        mvc.perform(get("/api/v1/links")).andExpect(jsonPath("$.items[0].clicks").value(2));
    }

    @Test
    void theHomePageIsNotTakenForAShortCode() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk()).andExpect(forwardedUrl("index.html"));
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    private ShortLink saved(String url, Instant expiresAt) {
        return links.save(new ShortLink("abc1234", url, expiresAt, Instant.now()));
    }
}
