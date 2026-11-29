package com.moviemux.ranking.domain.model;
/** Intentionally never includes credential, revision or provider URL. */
public record CollectionIntegrationStatus(String provider, boolean configured) {}
