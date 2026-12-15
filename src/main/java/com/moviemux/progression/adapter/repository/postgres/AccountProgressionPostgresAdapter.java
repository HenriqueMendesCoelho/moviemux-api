package com.moviemux.progression.adapter.repository.postgres;

import com.moviemux.progression.domain.exception.ProgressionDeniedException;
import com.moviemux.progression.domain.model.InitialXpPolicy;
import com.moviemux.progression.domain.model.BadgeAcknowledgement;
import com.moviemux.progression.domain.model.LevelBadge;
import com.moviemux.progression.domain.model.LevelProgress;
import com.moviemux.progression.domain.model.LevelProgressCalculator;
import com.moviemux.progression.domain.model.SemanticNavigation;
import com.moviemux.progression.domain.model.NavigationXpPolicy;
import com.moviemux.progression.domain.repository.AccountProgression;
import com.moviemux.progression.domain.repository.ProgressionEarning;
import com.moviemux.progression.domain.repository.XpEventMultiplier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AccountProgressionPostgresAdapter implements AccountProgression, ProgressionEarning {
  private static final UUID GLOBAL_ITEM = new UUID(0,0);
  private static final LevelProgressCalculator CALCULATOR = new LevelProgressCalculator(new InitialXpPolicy());
  private final NamedParameterJdbcTemplate jdbc;

  private final NavigationXpPolicy navigationPolicy;
  private final XpEventMultiplier events;

  public AccountProgressionPostgresAdapter(NamedParameterJdbcTemplate jdbc,
      NavigationXpPolicy navigationPolicy, XpEventMultiplier events) {
    this.jdbc = Objects.requireNonNull(jdbc);
    this.navigationPolicy = Objects.requireNonNull(navigationPolicy);
    this.events = Objects.requireNonNull(events);
  }

  @Override @Transactional(readOnly=true)
  public LevelProgress get(UUID accountId) {
    if(accountId==null || !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from user_statistics where user_id=:account and consecutive_failed_login_attempts<10)
        """,Map.of("account",accountId),Boolean.class))) throw new ProgressionDeniedException();
    return snapshot(accountId);
  }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void movieRated(UUID accountId, UUID itemId, boolean writtenComment) {
    int multiplier = eventMultiplier();
    claim(accountId,"MOVIE_RATING",itemId,InitialXpPolicy.MOVIE_RATING_UNITS * multiplier);
    if (writtenComment) claim(accountId,"MOVIE_COMMENT",itemId,50 * multiplier);
  }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void movieCommented(UUID accountId, UUID itemId) {
    claim(accountId,"MOVIE_COMMENT",itemId,50 * eventMultiplier());
  }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void watchlistMovieAdded(UUID accountId, long tmdbId) {
    if (tmdbId > 0) claim(accountId,"WATCHLIST_ADDITION",new UUID(0,tmdbId),30 * eventMultiplier());
  }

  private int eventMultiplier() {
    return events.multiplierAt(jdbc.queryForObject("select transaction_timestamp()",Map.of(),OffsetDateTime.class));
  }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void movieIncluded(UUID accountId, UUID itemId) { claim(accountId,"MOVIE_INCLUSION",itemId,InitialXpPolicy.MOVIE_INCLUSION_UNITS * eventMultiplier()); }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void copiedMovieRating(UUID accountId, UUID itemId) { claim(accountId,"MOVIE_RATING",itemId,0); }

  @Override @Transactional(propagation=Propagation.MANDATORY)
  public void episodeRated(UUID accountId, UUID itemId) { claim(accountId,"EPISODE_RATING",itemId,InitialXpPolicy.EPISODE_RATING_UNITS * eventMultiplier()); }

  private void claim(UUID accountId,String kind,UUID itemId,int units) {
    Objects.requireNonNull(itemId);
    // Caller has already checked route permission and written the eligible source. Account XP lock is acquired last.
    lockAccount(accountId);
    if(jdbc.update("""
        insert into progression_claim(account_id,event_kind,item_id,units,policy_version)
        values(:account,:kind,:item,:units,:policy) on conflict do nothing
        """,Map.of("account",accountId,"kind",kind,"item",itemId,"units",units,"policy","xp-v2"))==1 && units>0) {
      jdbc.update("update progression_account set xp_units=xp_units+:units where account_id=:account",
          Map.of("units",units,"account",accountId));
    }
  }

  @Override @Transactional
  public LevelProgress navigate(UUID accountId, SemanticNavigation navigation) {
    Objects.requireNonNull(navigation);
    // Lock the collection before account XP state, consistent with the mutation path.
    if(navigation.collectionId()!=null) requireScope(accountId,navigation);
    requireEnabled(accountId);
    var state=lockAccount(accountId);
    OffsetDateTime now=jdbc.queryForObject("select clock_timestamp()",Map.of(),OffsetDateTime.class);
    LocalDate day=now.withOffsetSameInstant(ZoneOffset.UTC).toLocalDate();
    int used=day.equals(state.day())?state.units():0;
    int award=navigationPolicy.awardForEvent(used,events.multiplierAt(now));
    if(award==0) return snapshot(accountId);
    // Resolve canonical movie instead of trusting collection entry IDs as distinct content.
    UUID item=navigation.collectionId()==null?GLOBAL_ITEM:navigation.collectionId();
    if(navigation.entryId()!=null) {
      item=jdbc.queryForObject("select movie_id from ranking_movie_entry where ranking_id=:ranking and entry_id=:entry",
          Map.of("ranking",navigation.collectionId(),"entry",navigation.entryId()),UUID.class);
    }
    var params=new HashMap<String,Object>();
    params.put("account",accountId); params.put("action",navigation.action().name()); params.put("item",item);
    params.put("now",now); params.put("cutoff",now.minusSeconds(NavigationXpPolicy.COOLDOWN_SECONDS));
    jdbc.update("delete from progression_navigation_recent where account_id=:account and awarded_at<=:cutoff",params);
    int inserted=jdbc.update("""
        insert into progression_navigation_recent(account_id,action,item_id,awarded_at)
        values(:account,:action,:item,:now) on conflict do nothing
        """,params);
    if(inserted==1) {
      jdbc.update("""
          update progression_account set xp_units=xp_units+:award,
          navigation_day=:day,navigation_units=:used where account_id=:account
          """,Map.of("account",accountId,"award",award,"day",day,"used",used+award));
    }
    return snapshot(accountId);
  }

  @Override @Transactional(readOnly=true)
  public BadgeAcknowledgement acknowledged(UUID accountId) {
    if(accountId==null || !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from user_statistics where user_id=:account and consecutive_failed_login_attempts<10)
        """,Map.of("account",accountId),Boolean.class))) throw new ProgressionDeniedException();
    return readAcknowledgement(accountId);
  }

  @Override @Transactional
  public LevelProgress acknowledge(UUID accountId,Integer levelBadge,boolean legacyBadge) {
    BadgeAcknowledgement.validateSelection(levelBadge,legacyBadge);
    requireEnabled(accountId);
    lockAccount(accountId);
    var value=snapshot(accountId);
    var previous=readAcknowledgement(accountId);
    boolean currentlyGranted=false;
    if(legacyBadge && !previous.acknowledgedLegacyBadge()) {
      var granted=jdbc.queryForList("""
          select granted from progression_legacy_badge where account_id=:account for share
          """,Map.of("account",accountId),Boolean.class);
      currentlyGranted=!granted.isEmpty() && granted.getFirst();
    }
    var next=previous.advance(levelBadge,legacyBadge,LevelBadge.highest(value.level()),currentlyGranted);
    var params=new HashMap<String,Object>();params.put("account",accountId);
    params.put("level",next.acknowledgedLevelBadge());params.put("legacy",next.acknowledgedLegacyBadge());
    jdbc.update("""
        update progression_account set acknowledged_level_badge=cast(:level as integer),
          acknowledged_legacy_badge=:legacy where account_id=:account
        """,params);
    return value;
  }

  private BadgeAcknowledgement readAcknowledgement(UUID accountId) {
    return jdbc.query("""
        select acknowledged_level_badge,acknowledged_legacy_badge from progression_account where account_id=:account
        """,Map.of("account",accountId),(row,i)->new BadgeAcknowledgement(
            row.getObject("acknowledged_level_badge",Integer.class),row.getBoolean("acknowledged_legacy_badge")))
        .stream().findFirst().orElse(new BadgeAcknowledgement(null,false));
  }

  private void requireScope(UUID actor,SemanticNavigation navigation) {
    var params=Map.of("account",actor,"ranking",navigation.collectionId());
    // Same ordering used by membership/grant modification. Keep READ for archived collection but never removed entries.
    var rows=jdbc.queryForList("select owner_user_id from ranking where id=:ranking for share",params,UUID.class);
    if(rows.isEmpty()) throw new ProgressionDeniedException();
    var membership=jdbc.queryForList("select active from ranking_membership where ranking_id=:ranking and user_id=:account for share",
        params,Boolean.class);
    if(membership.isEmpty() || !membership.getFirst()) throw new ProgressionDeniedException();
    if(!rows.getFirst().equals(actor) && !Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking_membership_grant where ranking_id=:ranking and user_id=:account and capability='READ')
        """,params,Boolean.class))) throw new ProgressionDeniedException();
    if(navigation.entryId()!=null && jdbc.queryForList("""
        select entry_id from ranking_movie_entry where ranking_id=:ranking and entry_id=:entry and removed_at is null for share
        """,Map.of("ranking",navigation.collectionId(),"entry",navigation.entryId()),UUID.class).isEmpty())
      throw new ProgressionDeniedException();
  }

  private void requireEnabled(UUID actor) {
    if(actor==null || jdbc.queryForList("""
        select user_id from user_statistics where user_id=:account and consecutive_failed_login_attempts<10 for share
        """,Map.of("account",actor),UUID.class).isEmpty()) throw new ProgressionDeniedException();
  }

  private record NavigationState(LocalDate day,int units) {}
  private NavigationState lockAccount(UUID actor) {
    var params=Map.of("account",Objects.requireNonNull(actor));
    jdbc.update("insert into progression_account(account_id) values(:account) on conflict do nothing",params);
    return jdbc.queryForObject("""
        select navigation_day,navigation_units from progression_account where account_id=:account for update
        """,params,(row,n)->new NavigationState(row.getObject("navigation_day",LocalDate.class),row.getInt("navigation_units")));
  }
  private LevelProgress snapshot(UUID actor) {
    var rows=jdbc.queryForList("select xp_units from progression_account where account_id=:account",
        Map.of("account",actor),BigDecimal.class);
    BigInteger total=rows.isEmpty()?BigInteger.ZERO:rows.getFirst().toBigIntegerExact();
    return CALCULATOR.calculate(total);
  }
}
