package com.moviemux.ranking.domain.port;
import java.util.UUID;
public interface RankingShareSettings {
  String current(UUID rank,UUID actor);
  String rotate(UUID rank,UUID actor);
}
