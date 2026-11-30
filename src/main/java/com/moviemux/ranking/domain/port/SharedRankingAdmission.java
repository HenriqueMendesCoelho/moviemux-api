package com.moviemux.ranking.domain.port;
import java.util.UUID;
public interface SharedRankingAdmission {
  RankingAdmissionRequests.Discovery discover(String token,UUID actor);
  boolean request(String token,UUID actor);
  void join(String token,UUID actor);
}
