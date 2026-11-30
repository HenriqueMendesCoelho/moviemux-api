package com.moviemux.ranking.domain.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.regex.Pattern;

public final class RankingShareToken {
  private static final Pattern CANONICAL=Pattern.compile("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]");
  private static final SecureRandom RANDOM=new SecureRandom();
  private RankingShareToken() {}
  public static boolean valid(String token) { return token!=null&&CANONICAL.matcher(token).matches(); }
  public static String generate() {
    byte[] bytes=new byte[32];RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }
  public static byte[] digest(String token) {
    if(!valid(token)) throw new IllegalArgumentException("Invalid share token");
    try { return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)); }
    catch(NoSuchAlgorithmException unavailable) { throw new IllegalStateException("Share digest unavailable",unavailable); }
  }
}
