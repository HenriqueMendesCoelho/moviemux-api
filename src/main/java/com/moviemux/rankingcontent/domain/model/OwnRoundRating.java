package com.moviemux.rankingcontent.domain.model;

import java.util.Objects;
import java.util.UUID;

/** Result of a new contextual write, not a reconstitution rule for historical ratings. */
public record OwnRoundRating(UUID roundId, int score, String comment) {
  public OwnRoundRating(UUID roundId,int score){this(roundId,score,null);}
  public OwnRoundRating { Objects.requireNonNull(roundId, "roundId"); }
  @Override public String toString(){return "OwnRoundRating[redacted]";}
}
