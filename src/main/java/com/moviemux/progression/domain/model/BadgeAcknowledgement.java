package com.moviemux.progression.domain.model;

import com.moviemux.progression.domain.exception.InvalidBadgeAcknowledgementException;

/** Own account's durable recognition state, not authority to grant awards. */
public record BadgeAcknowledgement(Integer acknowledgedLevelBadge, boolean acknowledgedLegacyBadge) {
  public static void validateSelection(Integer level,boolean legacy) {
    if ((level==null && !legacy) ||
        (level!=null && !level.equals(LevelBadge.highest(level.longValue()))))
      throw new InvalidBadgeAcknowledgementException();
  }
  public BadgeAcknowledgement advance(Integer requestedLevel,boolean requestedLegacy,
      Integer earnedLevel,boolean currentlyGrantedLegacy) {
    validateSelection(requestedLevel,requestedLegacy);
    if (requestedLevel!=null && (earnedLevel==null || requestedLevel>earnedLevel))
      throw new InvalidBadgeAcknowledgementException();
    if (requestedLegacy && !acknowledgedLegacyBadge && !currentlyGrantedLegacy)
      throw new InvalidBadgeAcknowledgementException();
    Integer next=acknowledgedLevelBadge;
    if(requestedLevel!=null && (next==null || requestedLevel>next)) next=requestedLevel;
    return new BadgeAcknowledgement(next,acknowledgedLegacyBadge || requestedLegacy);
  }
}
