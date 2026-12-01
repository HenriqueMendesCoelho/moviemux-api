package com.moviemux.friendship.domain;

import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class FriendshipView {
 private FriendshipView(){}
 public enum View { FRIENDS, INCOMING, OUTGOING, BLOCKED }
 public enum Action { ACCEPT, DECLINE, REMOVE, BLOCK, UNBLOCK }
 public record Identity(String displayName,DisplayProgressionBadge progressionBadge,String avatarUrl){public Identity(String displayName,DisplayProgressionBadge progressionBadge){this(displayName,progressionBadge,null);}}
 public record Candidate(UUID recipientId,Identity identity){}
 public record Friend(UUID friendshipId,Identity identity,OffsetDateTime createdAt){}
 public record Page<T>(List<T> items,UUID nextCursor){}
 public record Requested(UUID friendshipId,boolean created){}
}
