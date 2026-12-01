package com.moviemux.friendship.domain;

public final class FriendshipFailure extends RuntimeException {
 public enum Reason { NOT_FOUND, INVALID_REQUEST, INCOMING_PENDING, COOLDOWN, INVALID_TRANSITION, RATE_LIMIT, PENDING_LIMIT, USERNAME_UNAVAILABLE, USERNAME_COOLDOWN, LOOKUP_LIMIT }
 private final Reason reason;
 public FriendshipFailure(Reason reason){super(reason.name());this.reason=reason;}
 public Reason reason(){return reason;}
}
