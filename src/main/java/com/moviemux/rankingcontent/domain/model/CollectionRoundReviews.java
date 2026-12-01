package com.moviemux.rankingcontent.domain.model;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record CollectionRoundReviews(UUID roundId, Boolean revealed, List<Review> items, long total) {
  public CollectionRoundReviews { items=List.copyOf(items); }
  public enum Order { NAME_ASC,NAME_DESC,SCORE_DESC,UPDATED_DESC }
  public record OwnStatus(UUID roundId,boolean present,Integer score,OffsetDateTime recoverableUntil) {
    public OwnStatus(UUID roundId,boolean present,Integer score){this(roundId,present,score,null);}
  }
  public record Review(UUID publicCode, String displayName, boolean deleted, boolean own,
      Integer score, OffsetDateTime createdAt, OffsetDateTime updatedAt, DisplayProgressionBadge progressionBadge,String avatarUrl) {
    public Review(UUID publicCode,String displayName,boolean deleted,boolean own,Integer score,OffsetDateTime createdAt,OffsetDateTime updatedAt,DisplayProgressionBadge progressionBadge){this(publicCode,displayName,deleted,own,score,createdAt,updatedAt,progressionBadge,null);}
    public Review(UUID publicCode,String displayName,boolean deleted,boolean own,Integer score,OffsetDateTime createdAt,OffsetDateTime updatedAt) {
      this(publicCode,displayName,deleted,own,score,createdAt,updatedAt,null,null);
    }
  }
}
