package com.moviemux.progression.domain.exception;

/** A badge selection was malformed, unearned, or currently unavailable. */
public class InvalidBadgeAcknowledgementException extends RuntimeException {
  public InvalidBadgeAcknowledgementException(){super("Invalid badge acknowledgement");}
}
