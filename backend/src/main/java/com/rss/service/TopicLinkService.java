package com.rss.service;

import com.rss.dto.TopicLinkDto;
import com.rss.entity.TopicLink;
import com.rss.entity.Visitor;
import com.rss.repository.SubscriptionRepository;
import com.rss.repository.TopicLinkRepository;
import com.rss.repository.VisitorRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.regex.Pattern;

/** Creates, rotates and resolves the unguessable public link tokens of a visitor's topics. */
@Service
public class TopicLinkService {

    public record ResolvedTopic(Long topicLinkId, Long visitorId, String topic) {
    }

    private static final Pattern TOKEN_SHAPE = Pattern.compile("^[A-Za-z0-9_-]{32}$");
    private static final Duration ACCESS_RESOLUTION = Duration.ofHours(1);
    private static final int MAX_ATTEMPTS = 5;

    private final TopicLinkRepository topicLinkRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final VisitorRepository visitorRepository;
    private final SecureRandom random = new SecureRandom();

    public TopicLinkService(TopicLinkRepository topicLinkRepository,
                            SubscriptionRepository subscriptionRepository,
                            VisitorRepository visitorRepository) {
        this.topicLinkRepository = topicLinkRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.visitorRepository = visitorRepository;
    }

    /** Returns the link for the topic, creating it on first use. */
    public TopicLinkDto getOrCreate(Visitor owner, String topic, String baseUrl) {
        requireTopic(owner, topic);
        TopicLink link = topicLinkRepository.findByVisitorIdAndTopic(owner.getId(), topic).orElse(null);
        if (link == null) {
            link = insert(owner, topic);
        }
        return toDto(link, baseUrl);
    }

    /** Replaces the token of the topic's link, so the old URLs stop working. */
    public TopicLinkDto regenerate(Visitor owner, String topic, String baseUrl) {
        requireTopic(owner, topic);
        TopicLink link = topicLinkRepository.findByVisitorIdAndTopic(owner.getId(), topic).orElse(null);
        if (link == null) {
            return toDto(insert(owner, topic), baseUrl);
        }
        String old = link.getToken();
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String token = newToken();
            if (token.equals(old)) continue;
            link.setToken(token);
            try {
                return toDto(topicLinkRepository.saveAndFlush(link), baseUrl);
            } catch (DataIntegrityViolationException collision) {
                // token already taken; try another
            }
        }
        throw new IllegalStateException("Could not generate a unique link token");
    }

    /** The topic a public token points to, if the token is valid and the topic still exists. */
    public Optional<ResolvedTopic> resolve(String token) {
        if (token == null || !TOKEN_SHAPE.matcher(token).matches()) return Optional.empty();
        return topicLinkRepository.findByToken(token)
                .filter(l -> subscriptionRepository.existsByVisitorIdAndTopic(l.getVisitorId(), l.getTopic()))
                .map(l -> new ResolvedTopic(l.getId(), l.getVisitorId(), l.getTopic()));
    }

    /** Records a public fetch, writing at most once per hour for the link and for its owner. */
    public void recordAccess(Long topicLinkId) {
        if (topicLinkId == null) return;
        Instant now = Instant.now();
        Instant threshold = now.minus(ACCESS_RESOLUTION);
        topicLinkRepository.findById(topicLinkId).ifPresent(link -> {
            if (link.getLastAccessedAt() == null || link.getLastAccessedAt().isBefore(threshold)) {
                link.setLastAccessedAt(now);
                topicLinkRepository.save(link);
            }
            visitorRepository.findById(link.getVisitorId()).ifPresent(visitor -> {
                if (visitor.getLastSeenAt() == null || visitor.getLastSeenAt().isBefore(threshold)) {
                    visitor.setLastSeenAt(now);
                    visitorRepository.save(visitor);
                }
            });
        });
    }

    private void requireTopic(Visitor owner, String topic) {
        if (topic == null || !subscriptionRepository.existsByVisitorIdAndTopic(owner.getId(), topic)) {
            throw new NoSuchElementException("You don't have this topic");
        }
    }

    private TopicLink insert(Visitor owner, String topic) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            TopicLink link = new TopicLink();
            link.setVisitorId(owner.getId());
            link.setTopic(topic);
            link.setToken(newToken());
            link.setCreatedAt(Instant.now());
            try {
                return topicLinkRepository.saveAndFlush(link);
            } catch (DataIntegrityViolationException e) {
                // Either the token collided or a concurrent request created the row for this topic.
                Optional<TopicLink> existing = topicLinkRepository.findByVisitorIdAndTopic(owner.getId(), topic);
                if (existing.isPresent()) return existing.get();
            }
        }
        throw new IllegalStateException("Could not generate a unique link token");
    }

    private String newToken() {
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static TopicLinkDto toDto(TopicLink link, String baseUrl) {
        String prefix = baseUrl + "/f/" + link.getToken();
        return new TopicLinkDto(link.getTopic(), prefix + ".xml", prefix + ".atom", prefix + ".json");
    }
}
