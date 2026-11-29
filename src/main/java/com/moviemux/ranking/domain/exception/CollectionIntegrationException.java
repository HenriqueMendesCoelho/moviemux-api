package com.moviemux.ranking.domain.exception;
public final class CollectionIntegrationException extends RuntimeException {
  public enum Reason { INVALID_WEBHOOK, KEY_UNAVAILABLE }
  private final Reason reason;
  public CollectionIntegrationException(Reason reason) { super("Collection integration request failed"); this.reason = reason; }
  public Reason reason() { return reason; }
}
