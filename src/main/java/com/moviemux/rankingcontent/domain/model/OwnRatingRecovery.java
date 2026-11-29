package com.moviemux.rankingcontent.domain.model;

import java.time.OffsetDateTime;
import java.util.UUID;

public final class OwnRatingRecovery {
  private OwnRatingRecovery() {}
  public record Removal(UUID roundId, OffsetDateTime recoverableUntil) {}
  public record Restoration(UUID roundId, Integer score) {}
}
