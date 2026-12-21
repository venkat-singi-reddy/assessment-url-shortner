package com.assessment.urlshortener.link;

import com.assessment.urlshortener.web.CodeAlreadyUsedException;
import com.assessment.urlshortener.web.InvalidLinkException;
import com.assessment.urlshortener.web.LinkExpiredException;
import com.assessment.urlshortener.web.LinkNotFoundException;
import com.assessment.urlshortener.web.StaleLinkException;
import java.time.Clock;
import java.time.Instant;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LinkService {

    static final int MAX_CODE_ATTEMPTS = 5;

    private final ShortLinkRepository links;
    private final CodeGenerator codes;
    private final UrlPolicy policy;
    private final Clock clock;

    public LinkService(ShortLinkRepository links, CodeGenerator codes, UrlPolicy policy, Clock clock) {
        this.links = links;
        this.codes = codes;
        this.policy = policy;
        this.clock = clock;
    }

    /**
     * Deliberately not transactional: each insert attempt runs in the repository's own transaction,
     * so a collision on the unique code can be retried after the failed one has rolled back.
     */
    public ShortLink create(String url, String customCode, Instant expiresAt, String ownBaseUrl) {
        String destination = policy.requireValidDestination(url, ownBaseUrl);
        requireFuture(expiresAt);
        if (customCode != null) {
            policy.requireAllowedCode(customCode);
            try {
                return insert(customCode, destination, expiresAt);
            } catch (DataIntegrityViolationException e) {
                throw new CodeAlreadyUsedException(customCode);
            }
        }
        for (int attempt = 1; ; attempt++) {
            try {
                return insert(codes.next(), destination, expiresAt);
            } catch (DataIntegrityViolationException e) {
                if (attempt == MAX_CODE_ATTEMPTS) {
                    throw new IllegalStateException("No free short code after " + attempt + " attempts", e);
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public Page<ShortLink> list(int page, int size) {
        return links.findAll(PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "id")));
    }

    @Transactional(readOnly = true)
    public ShortLink get(long id) {
        return links.findById(id).orElseThrow(LinkNotFoundException::new);
    }

    @Transactional(readOnly = true)
    public ShortLink resolve(String code) {
        ShortLink link = links.findByCode(code).orElseThrow(LinkNotFoundException::new);
        if (link.isExpired(clock.instant())) {
            throw new LinkExpiredException();
        }
        return link;
    }

    @Transactional
    public ShortLink update(long id, LinkUpdate update, String ownBaseUrl) {
        ShortLink link = get(id);
        if (link.getVersion() != update.version()) {
            throw new StaleLinkException();
        }
        Instant now = clock.instant();
        if (update.url() != null) {
            link.redirectTo(policy.requireValidDestination(update.url(), ownBaseUrl), now);
        }
        if (Boolean.TRUE.equals(update.clearExpiry())) {
            link.expireAt(null, now);
        } else if (update.expiresAt() != null) {
            requireFuture(update.expiresAt());
            link.expireAt(update.expiresAt(), now);
        }
        return links.saveAndFlush(link);
    }

    @Transactional
    public void delete(long id) {
        links.delete(get(id));
    }

    private ShortLink insert(String code, String destination, Instant expiresAt) {
        return links.saveAndFlush(new ShortLink(code, destination, expiresAt, clock.instant()));
    }

    private void requireFuture(Instant expiresAt) {
        if (expiresAt != null && !expiresAt.isAfter(clock.instant())) {
            throw new InvalidLinkException("expiresAt", "must be in the future");
        }
    }
}
