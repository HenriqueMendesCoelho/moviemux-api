package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingShareUnavailableException;
import com.moviemux.ranking.domain.model.RankingShareToken;
import com.moviemux.ranking.domain.port.RankingShareSettings;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class RankingShareTokensPostgresAdapter implements RankingShareSettings {
  private final NamedParameterJdbcTemplate jdbc;
  private final SecretKeySpec key;
  private final SecureRandom random=new SecureRandom();

  public RankingShareTokensPostgresAdapter(NamedParameterJdbcTemplate jdbc,@Value("${jwt.secret}") String secret) {
    this.jdbc=jdbc;
    try {
      Mac mac=Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8),"HmacSHA256"));
      key=new SecretKeySpec(mac.doFinal("moviemux.collection.unlisted.envelope.v1".getBytes(StandardCharsets.US_ASCII)),"AES");
    } catch(GeneralSecurityException | IllegalArgumentException ex) { throw new RankingShareUnavailableException(); }
  }

  @Override public String current(UUID rank,UUID actor) {
    owner(rank,actor);
    byte[] envelope=jdbc.query("select token_envelope from ranking_share_token where ranking_id=:rank",Map.of("rank",rank),
        (r,i)->r.getBytes(1)).stream().findFirst().orElseThrow(RankingShareUnavailableException::new);
    if(envelope.length!=71) throw new RankingShareUnavailableException();
    var token=new String(crypt(Cipher.DECRYPT_MODE,rank,Arrays.copyOf(envelope,12),Arrays.copyOfRange(envelope,12,envelope.length)),
        StandardCharsets.US_ASCII);
    if(!RankingShareToken.valid(token)) throw new RankingShareUnavailableException();
    return token;
  }

  @Override public String rotate(UUID rank,UUID actor) {
    owner(rank,actor);return replace(rank);
  }

  private void owner(UUID rank,UUID actor) {
    if(jdbc.queryForList("""
        select r.id from ranking r where r.id=:rank and r.owner_user_id=:actor and
            r.visibility='UNLISTED' and r.archived_at is null for update
        """,Map.of("rank",rank,"actor",actor),UUID.class).isEmpty()) throw new RankingAccessDeniedException();
    if(jdbc.queryForList("""
        select u.id from "user" u join user_statistics s on s.user_id=u.id
        join ranking_membership m on m.user_id=u.id and m.ranking_id=:rank and m.active
        where u.id=:actor and s.consecutive_failed_login_attempts<10 for key share of u for share of s
        """,Map.of("rank",rank,"actor",actor),UUID.class).isEmpty()) throw new RankingAccessDeniedException();
  }

  // Caller already holds or created the ranking row in this transaction.
  String replace(UUID rank) {
    String token=RankingShareToken.generate();byte[] nonce=new byte[12];random.nextBytes(nonce);
    byte[] ciphertext=crypt(Cipher.ENCRYPT_MODE,rank,nonce,token.getBytes(StandardCharsets.US_ASCII));
    byte[] envelope=ByteBuffer.allocate(nonce.length+ciphertext.length).put(nonce).put(ciphertext).array();
    jdbc.update("""
        insert into ranking_share_token(ranking_id,token_digest,token_envelope) values (:rank,:digest,:envelope)
        on conflict(ranking_id) do update set token_digest=excluded.token_digest,token_envelope=excluded.token_envelope
        """,Map.of("rank",rank,"digest",RankingShareToken.digest(token),"envelope",envelope));
    return token;
  }

  void clear(UUID rank) {
    jdbc.update("delete from ranking_share_token where ranking_id=:rank",Map.of("rank",rank));
  }

  // First resolve candidate then lock rank and independently recheck current digest after lock.
  UUID resolveLocked(String token) {
    if(!RankingShareToken.valid(token)) throw new RankingAccessDeniedException();
    byte[] digest=RankingShareToken.digest(token);
    UUID rank=jdbc.queryForList("select ranking_id from ranking_share_token where token_digest=:digest",
        Map.of("digest",digest),UUID.class).stream().findFirst().orElseThrow(RankingAccessDeniedException::new);
    if(jdbc.queryForList("select id from ranking where id=:rank and visibility='UNLISTED' and archived_at is null for update",
        Map.of("rank",rank),UUID.class).isEmpty()) throw new RankingAccessDeniedException();
    if(jdbc.queryForList("select ranking_id from ranking_share_token where ranking_id=:rank and token_digest=:digest",
        Map.of("rank",rank,"digest",digest),UUID.class).isEmpty()) throw new RankingAccessDeniedException();
    return rank;
  }

  private byte[] crypt(int mode,UUID rank,byte[] nonce,byte[] payload) {
    try {
      var cipher=Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(mode,key,new GCMParameterSpec(128,nonce));
      cipher.updateAAD(ByteBuffer.allocate(16).putLong(rank.getMostSignificantBits()).putLong(rank.getLeastSignificantBits()).array());
      return cipher.doFinal(payload);
    } catch(GeneralSecurityException failure) { throw new RankingShareUnavailableException(); }
  }
}
