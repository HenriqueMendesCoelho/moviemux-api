package com.moviemux.ranking.domain.model;

import java.util.List;
import java.util.UUID;

/** Redacted contextual Discord history and outcomes; no provider identifiers or rating content. */
public final class CollectionDiscordBackfill {
  private CollectionDiscordBackfill() {}

  public enum Mode { SEND_MISSING, REFRESH_EXISTING, RETRY_FAILED }
  public enum Status { UNSENT, QUEUED, SYNCED, EXHAUSTED, UNCERTAIN, CONCEALED }
  public enum ResultStatus {
    QUEUED, ALREADY_QUEUED, ALREADY_SYNCED, EXHAUSTED, UNCERTAIN, NOT_ELIGIBLE, CONCEALED_ACCEPTED
  }

  public record Item(UUID roundId, UUID entryId, String title, long roundNumber, Status status) {}
  public record Page(UUID revision, boolean dispatchEnabled, List<Item> items, UUID nextAfter) {
    public Page { items = List.copyOf(items); }
  }
  public record Outcome(UUID roundId, ResultStatus status) {}
  public record Result(UUID revision, List<Outcome> items) {
    public Result { items = List.copyOf(items); }
  }
}
