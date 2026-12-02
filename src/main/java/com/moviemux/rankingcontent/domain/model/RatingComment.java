package com.moviemux.rankingcontent.domain.model;

import com.moviemux.rankingcontent.domain.exception.InvalidOwnRoundRatingException;

/** Explicit null clears; omitted PATCH preserves. Text is never interpreted as HTML. */
public record RatingComment(boolean supplied, String value) {
  public static final int MAX_LENGTH=500;
  public RatingComment {
    if (!supplied && value!=null) throw new InvalidOwnRoundRatingException();
    value=normalize(value);
  }
  public static RatingComment omitted(){return new RatingComment(false,null);}
  public static RatingComment supplied(String value){return new RatingComment(true,value);}
  private static String normalize(String value) {
    if(value==null)return null;
    if(value.length()>MAX_LENGTH)throw new InvalidOwnRoundRatingException();
    if(value.codePoints().anyMatch(c->(Character.isISOControl(c)&&c!='\n'&&c!='\t'&&c!='\r')||(c>=0xd800&&c<=0xdfff)))
      throw new InvalidOwnRoundRatingException();
    var text=value.replace("\r\n","\n").replace('\r','\n');
    int start=0,end=text.length();
    while(start<end&&edgeSpace(text.charAt(start)))start++;
    while(end>start&&edgeSpace(text.charAt(end-1)))end--;
    return start==end?null:text.substring(start,end);
  }
  private static boolean edgeSpace(char value){return value=='\t'||value=='\n'||Character.isSpaceChar(value);}
  @Override public String toString(){return "RatingComment[redacted]";}
}
