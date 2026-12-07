package com.moviemux.wishlist.domain.model;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Account-scoped, read-only follow projection. */
public final class FollowedWishlist {
  private FollowedWishlist() {}

  public record Status(boolean following, boolean muted) {}

  public record Summary(
      UUID id,
      String name,
      String ownerName,
      long movieCount,
      boolean muted,
      OffsetDateTime followedAt,
      OffsetDateTime updatedAt) {}

  public record Follower(UUID id, String name, String avatarUrl) {}

  public record FollowerPage(List<Follower> items, UUID nextCursor) {}

  public record Page(List<Summary> items, UUID nextCursor) {}
}
