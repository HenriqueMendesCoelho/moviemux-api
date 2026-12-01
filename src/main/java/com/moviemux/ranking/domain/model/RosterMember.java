package com.moviemux.ranking.domain.model;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** Collection-local selector and intentional display-only profile data, never an account/author ID. */
public record RosterMember(UUID membershipId, String displayName, Set<RankingCapability> capabilities, DisplayProgressionBadge progressionBadge,String avatarUrl) {
  public RosterMember(UUID membershipId,String displayName,Set<RankingCapability> capabilities,DisplayProgressionBadge progressionBadge){this(membershipId,displayName,capabilities,progressionBadge,null);}
  public RosterMember(UUID membershipId,String displayName,Set<RankingCapability> capabilities){this(membershipId,displayName,capabilities,null);}
  public RosterMember {
    Objects.requireNonNull(membershipId, "membershipId");
    capabilities = Set.copyOf(capabilities);
  }
}
