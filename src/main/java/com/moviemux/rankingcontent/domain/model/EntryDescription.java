package com.moviemux.rankingcontent.domain.model;

import com.moviemux.rankingcontent.domain.exception.InvalidEntryDescriptionException;

public final class EntryDescription {
  private EntryDescription() {}
  public static String normalize(String value) {
    if (value == null) return null;
    if (value.codePoints().anyMatch(cp -> (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE)
        || (Character.isISOControl(cp) && cp != '\n' && cp != '\r' && cp != '\t')))
      throw new InvalidEntryDescriptionException();
    int start=0,end=value.length();
    while(start<end && whitespace(value.codePointAt(start))) start+=Character.charCount(value.codePointAt(start));
    while(end>start && whitespace(value.codePointBefore(end))) end-=Character.charCount(value.codePointBefore(end));
    String normalized=value.substring(start,end);
    if (normalized.isEmpty()) return null;
    if(normalized.codePointCount(0,normalized.length())>500)throw new InvalidEntryDescriptionException();
    return normalized;
  }
  private static boolean whitespace(int cp){return Character.isWhitespace(cp)||Character.isSpaceChar(cp);}
}
