package com.moviemux.progression.domain.model;

/** Own account's durable recognition state, not authority to grant awards. */
public record BadgeAcknowledgement(Integer acknowledgedLevelBadge, boolean acknowledgedLegacyBadge) {}
