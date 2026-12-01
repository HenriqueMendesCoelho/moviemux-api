package com.moviemux.friendship.domain;

import com.moviemux.friendship.domain.FriendshipFailure.Reason;
import java.util.Locale;
import java.util.regex.Pattern;

/** Deliberate, ASCII-only normalization, independent of free display names. */
public final class FriendshipUsername {
 private FriendshipUsername(){}
 private static final Pattern VALID=Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.]{1,28}[A-Za-z0-9]");
 public static String normalize(String raw){
   if(raw==null||raw.length()>128)throw new FriendshipFailure(Reason.INVALID_REQUEST);
   String value=raw.strip();
   if(value.startsWith("@"))value=value.substring(1);
   if(!VALID.matcher(value).matches())throw new FriendshipFailure(Reason.INVALID_REQUEST);
   return value.toLowerCase(Locale.ROOT);
 }
}
