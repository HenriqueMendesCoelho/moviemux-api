package com.moviemux.progression.domain.repository;
import java.util.UUID;
public interface LegacyBadge {
  boolean own(UUID accountId);
  boolean adminGet(UUID actor, UUID subject);
  void adminSet(UUID actor, UUID subject, boolean granted);
}
