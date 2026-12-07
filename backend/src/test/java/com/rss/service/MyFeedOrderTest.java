package com.rss.service;

import com.rss.entity.Subscription;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MyFeedOrderTest {

    private static Subscription sub(long feedId, Integer order, long createdSec) {
        Subscription s = new Subscription();
        s.setFeedId(feedId);
        s.setSortOrder(order);
        s.setCreatedAt(Instant.ofEpochSecond(createdSec));
        return s;
    }

    private static List<Long> feedIds(List<Subscription> subs) {
        return subs.stream().map(Subscription::getFeedId).toList();
    }

    @Test
    void visitorOrderPutsNullSortOrderLastAndTiesByCreatedAt() {
        List<Subscription> subs = new ArrayList<>(List.of(
                sub(1, null, 10), sub(2, 2, 30), sub(3, 1, 40), sub(4, null, 5), sub(5, 2, 20)));
        subs.sort(MyFeedService.VISITOR_ORDER);
        assertEquals(List.of(3L, 5L, 2L, 4L, 1L), feedIds(subs));
    }

    @Test
    void applyOrderUsesGivenOrderIgnoresUnknownAndDuplicatesAndAppendsMissing() {
        List<Subscription> current = List.of(sub(1, 1, 10), sub(2, 2, 20), sub(3, 3, 30), sub(4, null, 40));
        List<Subscription> result = MyFeedService.applyOrder(current, List.of(3L, 99L, 3L, 1L));
        assertEquals(List.of(3L, 1L, 2L, 4L), feedIds(result));
    }
}
