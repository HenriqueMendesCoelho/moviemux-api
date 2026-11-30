package com.moviemux.progression.domain.exception;

public class ProgressionDeniedException extends RuntimeException {
  public ProgressionDeniedException() { super("Progression unavailable"); }
}
