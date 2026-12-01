package com.moviemux.avatar.domain;
import java.util.UUID;
/** Display-only path for an already-authorized live identity. Retrieval still rechecks current scope. */
public final class AvatarPath {
 private AvatarPath(){}
 public static String of(UUID version,String visibleName){
   if(version==null||visibleName==null||visibleName.indexOf('@')>=0||
      visibleName.codePoints().allMatch(cp->Character.isWhitespace(cp)||Character.isSpaceChar(cp))||
      visibleName.codePoints().anyMatch(Character::isISOControl))return null;
   return "/avatars/"+version;
 }
}
