package com.moviemux.rankingcontent.domain.model;

import java.util.List;
import java.util.UUID;

/** Explicit selected targets; preview tokens and values never enter logs. */
public record BulkRatingCopyCommand(UUID sourceRankingId,UUID destinationRankingId,List<Item> items) {
  public BulkRatingCopyCommand { if(items!=null)items=List.copyOf(items); }
  public record Item(UUID destinationEntryId,UUID destinationRoundId,String previewToken) {
    @Override public String toString(){return "Item[redacted]";}
  }
  @Override public String toString(){return "BulkRatingCopyCommand[redacted]";}
}
