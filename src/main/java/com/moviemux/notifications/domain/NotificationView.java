package com.moviemux.notifications.domain;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class NotificationView {
    private NotificationView() {}
    public enum Kind { COLLECTION_MOVIE_ADDED, RECOMMENDATION_RECEIVED, FRIENDSHIP_REQUESTED, WATCHLIST_MOVIE_ADDED }
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Item(UUID notificationId, Kind kind, OffsetDateTime createdAt, boolean unread,
                       String title, String collectionName, UUID scopeId, UUID targetId) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Page(List<Item> items, UUID nextCursor) {}
    public record Count(long count) {}
}
