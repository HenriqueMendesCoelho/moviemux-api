package com.moviemux.ranking.domain.repository;
import java.util.UUID;
/** Shared instance-wide collection quota; call inside the existing authorized transaction. */
public interface CollectionParticipationQuota {
  void requireJoin(UUID actor);
  void requireCreate(UUID actor);
}
