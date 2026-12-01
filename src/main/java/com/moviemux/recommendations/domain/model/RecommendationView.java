package com.moviemux.recommendations.domain.model;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class RecommendationView {
  private RecommendationView(){}
  public enum Direction { INCOMING, OUTGOING }
  public enum MediaType { MOVIE, TV }
  public record Identity(String displayName,DisplayProgressionBadge progressionBadge,String avatarUrl) {public Identity(String displayName,DisplayProgressionBadge progressionBadge){this(displayName,progressionBadge,null);}}
  public record Recipient(UUID recipientId,Identity identity) {}
  public record Card(MediaType mediaType,int tmdbId,String title,String posterPath,String message) {}
  public record Item(UUID recommendationId,Direction direction,Identity counterpart,Card card,
      OffsetDateTime createdAt,boolean unread,String response,OffsetDateTime respondedAt) {}
  public record Page<T>(List<T> items,UUID nextCursor){public Page{items=List.copyOf(items);}}
}
