package com.moviemux.media.cover;

public enum CoverKind {
 COLLECTION("collections"), WATCHLIST("watchlists");
 private final String prefix;
 CoverKind(String prefix){this.prefix=prefix;}
 public String prefix(){return prefix;}
}
