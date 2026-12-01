package com.moviemux.ranking.domain.port;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import com.moviemux.ranking.domain.model.RankingAdmission;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface RankingAdmissionRequests {
  record Settings(RankingAdmission admission,int pendingCount) {}
  enum State { MEMBER, PENDING, NONE }
  record Discovery(RankingAdmission admission,State state) {}
  record Request(UUID requestId,String displayName,OffsetDateTime requestedAt,DisplayProgressionBadge progressionBadge,String avatarUrl) {
    public Request(UUID requestId,String displayName,OffsetDateTime requestedAt,DisplayProgressionBadge progressionBadge){this(requestId,displayName,requestedAt,progressionBadge,null);}
    public Request(UUID requestId,String displayName,OffsetDateTime requestedAt){this(requestId,displayName,requestedAt,null);}
  }
  Settings settings(UUID rank,UUID actor);
  Settings set(UUID rank,UUID actor,RankingAdmission admission);
  Discovery discover(UUID rank,UUID actor);
  boolean request(UUID rank,UUID actor);
  List<Request> list(UUID rank,UUID actor);
  void decide(UUID rank,UUID actor,UUID request,boolean approve);
}
