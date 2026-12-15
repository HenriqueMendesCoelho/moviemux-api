package com.moviemux.kronusintegrationtool.domain.exception;

/** A remote failure is never equivalent to an empty catalog or a disabled integration. */
public final class IntegrationFailure extends RuntimeException {
  public enum Kind {
    REMOTE_STATUS,
    INVALID_RESPONSE,
    TRANSPORT
  }

  private final Kind kind;
  private final Integer status;
  private final java.time.Duration retryAfter;

  public IntegrationFailure(Kind kind, Integer status, Throwable cause) {
    this(kind,status,cause,null);
  }

  public IntegrationFailure(Kind kind, Integer status, Throwable cause, java.time.Duration retryAfter) {
    super("External integration failed", cause);
    this.kind = kind;
    this.status = status;
    this.retryAfter = retryAfter;
  }

  public java.time.Duration getRetryAfter() { return retryAfter; }

  public Kind getKind() {
    return kind;
  }

  public Integer getStatus() {
    return status;
  }
}
