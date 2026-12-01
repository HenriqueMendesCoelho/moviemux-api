package com.moviemux.avatar.domain;
public final class AvatarFailure extends RuntimeException {
 public enum Reason { INVALID_IMAGE, TOO_LARGE, DISABLED, UNAVAILABLE, RATE_LIMIT, NOT_FOUND }
 private final Reason reason;
 public AvatarFailure(Reason reason){super(reason.name());this.reason=reason;}
 public Reason reason(){return reason;}
}
