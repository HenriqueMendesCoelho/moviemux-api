package com.moviemux.wishlist.domain.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Account-scoped, read-only follow projection. */
public final class FollowedWishlist {
  private FollowedWishlist() {}

  public record Status(boolean following, boolean muted) {}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Summary(
      UUID id,
      String name,
      String ownerName,
      long movieCount,
      boolean muted,
      OffsetDateTime followedAt,
      OffsetDateTime updatedAt) {}

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Page(List<Summary> items, UUID nextCursor) {}
}
