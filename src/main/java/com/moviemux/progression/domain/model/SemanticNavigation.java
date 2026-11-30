package com.moviemux.progression.domain.model;

import java.util.UUID;

/** Closed semantic route vocabulary; target identifiers are validated again by persistence. */
public record SemanticNavigation(Action action, UUID collectionId, UUID entryId) {
  public enum Action { OPEN_COLLECTION, OPEN_MOVIE_ENTRY, OPEN_DISCOVER, OPEN_PROFILE }
  public SemanticNavigation {
    if (action == null) throw new IllegalArgumentException("Navigation action required");
    boolean valid = switch(action) {
      case OPEN_COLLECTION -> collectionId != null && entryId == null;
      case OPEN_MOVIE_ENTRY -> collectionId != null && entryId != null;
      case OPEN_DISCOVER, OPEN_PROFILE -> collectionId == null && entryId == null;
    };
    if (!valid) throw new IllegalArgumentException("Invalid navigation scope");
  }
}
