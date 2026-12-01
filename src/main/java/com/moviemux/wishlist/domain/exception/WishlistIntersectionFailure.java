package com.moviemux.wishlist.domain.exception;

public final class WishlistIntersectionFailure extends RuntimeException {
  public enum Reason { INVALID, NOT_FOUND, STALE }
  private final Reason reason;
  public WishlistIntersectionFailure(Reason reason) { super(reason.name()); this.reason=reason; }
  public Reason reason() { return reason; }
}
