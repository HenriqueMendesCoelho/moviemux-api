package com.moviemux.rankingcontent.domain.exception;
import java.util.UUID;
public final class EntryRecoveryRequiredException extends RuntimeException {
  private final UUID entryId,movieId,removalToken;
  public EntryRecoveryRequiredException(UUID entryId,UUID movieId,UUID removalToken){
    this.entryId=entryId;this.movieId=movieId;this.removalToken=removalToken;
  }
  public UUID entryId(){return entryId;}
  public UUID movieId(){return movieId;}
  public UUID removalToken(){return removalToken;}
}
