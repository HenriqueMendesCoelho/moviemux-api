package com.moviemux.ranking.domain.exception;

/** Admission would create another active collection membership above the account's participation cap. */
public final class RankingMembershipLimitException extends RuntimeException {}
