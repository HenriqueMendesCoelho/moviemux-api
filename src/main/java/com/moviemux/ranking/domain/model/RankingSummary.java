package com.moviemux.ranking.domain.model;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Current authorized metadata only. Name can be null for unnamed existing rankings. */
public record RankingSummary(UUID rankingId, String name, RankingVisibility visibility,
    RankingAdmission admission, Set<RankingCapability> capabilities, boolean owned, boolean archived,
    long movieCount, long memberCount, List<String> coverImages, OffsetDateTime lastActivityAt, OffsetDateTime createdAt) {

  public RankingSummary(UUID rankingId, String name, RankingVisibility visibility,
      RankingAdmission admission, Set<RankingCapability> capabilities) {
    this(rankingId, name, visibility, admission, capabilities, false, false, 0, 0, List.of(), null, null);
  }

  public RankingSummary {
    capabilities = capabilities == null ? null : Set.copyOf(capabilities);
    coverImages = List.copyOf(coverImages);
  }
}
