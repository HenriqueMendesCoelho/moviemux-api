package com.moviemux.rankingcontent.domain.exception;

/** Typed transport/response failure, deliberately without remote payload, message or cause. */
public final class TmdbProviderFailureException extends RuntimeException {
  public enum Kind { REMOTE_STATUS, INVALID_RESPONSE, TRANSPORT }

  private final Kind kind;
  private final Integer status;
  private final java.time.Duration retryAfter;

  private TmdbProviderFailureException(Kind kind, Integer status) {
    this(kind,status,null);
  }

  private TmdbProviderFailureException(Kind kind, Integer status, java.time.Duration retryAfter) {
    this.kind = kind;
    this.status = status;
    this.retryAfter = retryAfter;
  }

  public static TmdbProviderFailureException remoteStatus(int status) {
    return new TmdbProviderFailureException(Kind.REMOTE_STATUS, status);
  }

  public static TmdbProviderFailureException remoteStatus(int status, java.time.Duration retryAfter) {
    return new TmdbProviderFailureException(Kind.REMOTE_STATUS,status,retryAfter);
  }

  public java.time.Duration retryAfter() { return retryAfter; }

  public static TmdbProviderFailureException invalidResponse() {
    return new TmdbProviderFailureException(Kind.INVALID_RESPONSE, null);
  }

  public static TmdbProviderFailureException transport() {
    return new TmdbProviderFailureException(Kind.TRANSPORT, null);
  }

  public Kind kind() { return kind; }
  public Integer status() { return status; }
}
