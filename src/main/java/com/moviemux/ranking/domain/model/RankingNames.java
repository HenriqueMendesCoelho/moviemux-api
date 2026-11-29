package com.moviemux.ranking.domain.model;

/** Collection display name normalization shared by creation and owner settings. */
public final class RankingNames {
  private RankingNames() {}
  public static String normalize(String name) {
    if(name==null) throw new IllegalArgumentException();
    for(int i=0;i<name.length();i++) {
      char c=name.charAt(i);
      if(Character.isISOControl(c)) throw new IllegalArgumentException();
      if(Character.isHighSurrogate(c)) {
        if(i+1>=name.length() || !Character.isLowSurrogate(name.charAt(++i)))
          throw new IllegalArgumentException();
      } else if(Character.isLowSurrogate(c)) throw new IllegalArgumentException();
    }
    int start=0,end=name.length();
    while(start<end && whitespace(name.codePointAt(start))) start+=Character.charCount(name.codePointAt(start));
    while(end>start && whitespace(name.codePointBefore(end))) end-=Character.charCount(name.codePointBefore(end));
    String value=name.substring(start,end);
    int length=value.codePointCount(0,value.length());
    if(length<1 || length>120) throw new IllegalArgumentException();
    return value;
  }
  private static boolean whitespace(int codepoint) {
    return Character.isWhitespace(codepoint) || Character.isSpaceChar(codepoint);
  }
}
