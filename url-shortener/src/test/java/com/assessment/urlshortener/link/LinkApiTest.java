package com.assessment.urlshortener.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.assessment.urlshortener.ApiTest;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@ApiTest
class LinkApiTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    ShortLinkRepository links;

    @BeforeEach
    void clean() {
        links.deleteAll();
    }

    @Test
    void createsALinkWithAGeneratedCode() throws Exception {
        create("{\"url\": \"https://example.com/page\"}")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", matchesPattern("/api/v1/links/\\d+")))
                .andExpect(jsonPath("$.shortUrl").value(matchesPattern("https://sho\\.rt/[0-9A-Za-z]{7}")))
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/page"));
    }

    @Test
    void rejectsACustomCodeThatIsTaken() throws Exception {
        create("{\"url\": \"https://example.com/1\", \"customCode\": \"launch\"}").andExpect(status().isCreated());
        create("{\"url\": \"https://example.com/2\", \"customCode\": \"launch\"}")
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
        assertThat(links.findByCode("launch").orElseThrow().getOriginalUrl()).isEqualTo("https://example.com/1");
    }

    @Test
    void namesTheInvalidField() throws Exception {
        create("{\"url\": \" \"}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.url").exists());
        create("{\"url\": \"javascript:alert(1)\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.url").exists());
        create("{\"url\": \"https://example.com\", \"customCode\": \"a/b\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.customCode").exists());
        create("{\"url\": \"https://example.com\", \"expiresAt\": \"2020-01-01T00:00:00Z\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.expiresAt").exists());
        create("not json").andExpect(status().isBadRequest());
    }

    @Test
    void listNeverContainsTheOriginalUrlButTheSingleViewDoes() throws Exception {
        ShortLink link = saved("abc1234", "https://secret.example/path");

        String list = mvc.perform(get("/api/v1/links"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].code").value("abc1234"))
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("secret.example").doesNotContain("originalUrl");

        mvc.perform(get("/api/v1/links/{id}", link.getId()))
                .andExpect(jsonPath("$.originalUrl").value("https://secret.example/path"));
    }

    @Test
    void listsNewestFirstInPages() throws Exception {
        saved("first01", "https://example.com/1");
        saved("second2", "https://example.com/2");
        saved("third03", "https://example.com/3");

        mvc.perform(get("/api/v1/links").param("size", "2"))
                .andExpect(jsonPath("$.items[0].code").value("third03"))
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(get("/api/v1/links").param("size", "2").param("page", "1"))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].code").value("first01"));
        mvc.perform(get("/api/v1/links").param("size", "101")).andExpect(status().isBadRequest());
    }

    @Test
    void updateChangesOnlyWhatWasSent() throws Exception {
        ShortLink link = saved("abc1234", "https://example.com/old");

        update(link.getId(), "{\"url\": \"https://example.com/new\", \"version\": 0}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/new"))
                .andExpect(jsonPath("$.code").value("abc1234"))
                .andExpect(jsonPath("$.version").value(1));
        update(link.getId(), "{\"expiresAt\": \"2099-01-01T00:00:00Z\", \"version\": 1}")
                .andExpect(jsonPath("$.originalUrl").value("https://example.com/new"))
                .andExpect(jsonPath("$.expiresAt").value("2099-01-01T00:00:00Z"));
        update(link.getId(), "{\"clearExpiry\": true, \"version\": 2}")
                .andExpect(jsonPath("$.expiresAt").isEmpty());
    }

    @Test
    void updateFromAStaleVersionIsRefused() throws Exception {
        ShortLink link = saved("abc1234", "https://example.com/old");
        update(link.getId(), "{\"url\": \"https://example.com/winner\", \"version\": 0}").andExpect(status().isOk());

        update(link.getId(), "{\"url\": \"https://example.com/loser\", \"version\": 0}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(containsString("changed by someone else")));
        assertThat(links.findById(link.getId()).orElseThrow().getOriginalUrl()).isEqualTo("https://example.com/winner");
    }

    @Test
    void updateIsValidatedLikeCreate() throws Exception {
        ShortLink link = saved("abc1234", "https://example.com/old");

        update(link.getId(), "{\"url\": \"javascript:alert(1)\", \"version\": 0}").andExpect(status().isBadRequest());
        update(link.getId(), "{\"url\": \"https://example.com/new\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.version").exists());
        assertThat(links.findById(link.getId()).orElseThrow().getOriginalUrl()).isEqualTo("https://example.com/old");
    }

    @Test
    void deleteRemovesTheLink() throws Exception {
        ShortLink link = saved("abc1234", "https://example.com");

        mvc.perform(delete("/api/v1/links/{id}", link.getId())).andExpect(status().isNoContent());
        mvc.perform(get("/abc1234")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/links/{id}", link.getId())).andExpect(status().isNotFound());
    }

    @Test
    void unknownLinkIsNotFoundForEveryVerb() throws Exception {
        mvc.perform(get("/api/v1/links/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/links/999999/analytics")).andExpect(status().isNotFound());
        update(999999, "{\"url\": \"https://example.com\", \"version\": 0}").andExpect(status().isNotFound());
    }

    private ShortLink saved(String code, String url) {
        return links.save(new ShortLink(code, url, null, Instant.now()));
    }

    private ResultActions create(String json) throws Exception {
        return mvc.perform(post("/api/v1/links").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions update(long id, String json) throws Exception {
        return mvc.perform(patch("/api/v1/links/{id}", id).contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
