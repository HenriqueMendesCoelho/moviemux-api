package com.moviemux.ranking.domain.model;

/** Redacted owner-only diagnostics, counting disclosed round work only; no provider request. */
public record CollectionIntegrationDiagnostics(boolean configured,boolean dispatchEnabled,
    long pendingCount,long exhaustedCount,long reservedCount) {}
