package com.moviemux.recommendations.domain.model;

import com.moviemux.recommendations.domain.exception.RecommendationFailure;
import static com.moviemux.recommendations.domain.exception.RecommendationFailure.Reason.INVALID_REQUEST;

public final class RecommendationInput {
 private RecommendationInput(){}
 public static String text(String input,int max,boolean optional,boolean multiline) {
   if(input==null){if(optional)return null;throw new RecommendationFailure(INVALID_REQUEST);}
   var value=input.strip();
   if(value.isEmpty()||value.codePoints().allMatch(cp->Character.isWhitespace(cp)||Character.isSpaceChar(cp))){if(optional)return null;throw new RecommendationFailure(INVALID_REQUEST);}
   if(value.codePointCount(0,value.length())>max || value.codePoints().anyMatch(cp->
       Character.isISOControl(cp) && !(multiline&&(cp=='\n'||cp=='\t'))))
     throw new RecommendationFailure(INVALID_REQUEST);
   return value;
 }
 public static String poster(String path){
   if(path==null)return null;
   if(!path.matches("/[A-Za-z0-9_-]{1,150}[.](jpg|jpeg|png|webp)"))throw new RecommendationFailure(INVALID_REQUEST);
   return path;
 }
}
