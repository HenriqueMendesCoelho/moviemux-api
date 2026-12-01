package com.moviemux.wishlist.domain.model;

import java.util.List;

public final class WishlistIntersection {
  private WishlistIntersection(){}
  public record Item(int tmdbId){}
  public record Page(List<Item> items,Integer nextCursor) {
    public Page { items=List.copyOf(items); }
  }
  public record Removal(List<Integer> removedTmdbIds,int removedCount) {
    public Removal { removedTmdbIds=List.copyOf(removedTmdbIds); }
  }
}
