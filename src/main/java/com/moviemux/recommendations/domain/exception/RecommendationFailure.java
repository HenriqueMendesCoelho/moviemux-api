package com.moviemux.recommendations.domain.exception;

public class RecommendationFailure extends RuntimeException {
 public enum Reason { NOT_FOUND, INVALID_REQUEST, ALREADY_RESPONDED, RATE_LIMIT, TV_DISABLED }
 private final Reason reason;
 public RecommendationFailure(Reason reason){super(reason.name());this.reason=reason;}
 public Reason reason(){return reason;}
}
