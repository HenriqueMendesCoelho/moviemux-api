package com.moviemux.ranking.domain.model;

/** Private current-account context; directory and public projections never expose action proofs. */
public record RankingContextSummary(RankingSummary summary, boolean canShareOpenLink, boolean canManageSettings, boolean canLeave) {
  public RankingContextSummary(RankingSummary summary,boolean canShareOpenLink){this(summary,canShareOpenLink,false,false);}
}
