package com.moviemux.collectionintegrations;

import com.moviemux.ranking.adapter.repository.postgres.CollectionDiscordRefreshPostgresAdapter;
import com.moviemux.ranking.adapter.repository.postgres.CollectionIntegrationPostgresAdapter;
import com.moviemux.ranking.adapter.repository.rest.CollectionDiscordTransport;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingArchivedReadOnlyException;
import com.moviemux.ranking.domain.model.CollectionDiscordBackfill.*;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import com.moviemux.ranking.domain.usecase.impl.CollectionIntegrationsUseCaseImpl;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

/** Synthetic fixture shared by the disposable-DB integration test and focused local runner. */
public final class CollectionDiscordBackfillScenario {
  private static final String KEY = Base64.getEncoder().encodeToString(new byte[32]);
  private static final String WEBHOOK = "https://discord.com/api/webhooks/123456789012345678/synthetic_token_not_a_real_secret";
  private static final String KNOWN = "123456789012345679";
  private record Film(UUID entry, UUID round) {}
  private record Send(String messageId, Map<String,Object> payload) {}

  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final CollectionIntegrationsUseCaseImpl useCase;

  public CollectionDiscordBackfillScenario(JdbcTemplate jdbc, TransactionTemplate tx) {
    this.jdbc = jdbc;
    this.tx = tx;
    this.useCase = new CollectionIntegrationsUseCaseImpl(new CollectionIntegrationPostgresAdapter(jdbc, KEY, true));
  }

  public void run() {
    UUID owner = account(), member = account(), outsider = account();
    RankingActor authorized = new RankingActor(owner, true);
    UUID ranking = collection(owner), foreign = collection(outsider), cutover = collection(owner);
    jdbc.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values (?,?,true,now())", ranking, member);
    Film missing = film(ranking,"Old unsent",true,false);
    Film known = film(ranking,"Known",true,false);
    Film pending = film(ranking,"Pending",true,false);
    Film exhausted = film(ranking,"Exhausted",true,false);
    Film uncertain = film(ranking,"Uncertain",true,false);
    Film hidden = film(ranking,"Hidden",false,false);
    Film removed = film(ranking,"Removed",true,true);
    Film other = film(foreign,"Other collection",true,false);
    UUID author = UUID.randomUUID();
    jdbc.update("insert into ranking_author_identity(ranking_id,author_id,account_id,deleted_public_code) values (?,?,?,?)",
        ranking,author,owner,UUID.randomUUID());
    jdbc.update("insert into ranking_movie_rating(ranking_id,round_id,author_id,score,created_at) values (?,?,?,10,now())",
        ranking,hidden.round(),author);

    equal(preview(authorized,ranking,50,null,null).revision(),null,"unconfigured revision");
    equal(preview(authorized,ranking,50,null,null).items().size(),0,"unconfigured preview");
    tx.executeWithoutResult(s -> useCase.configureDiscord(authorized,ranking,WEBHOOK));
    equal(queueCount(ranking),0L,"configuration must not queue old rounds");
    UUID revision = preview(authorized,ranking,50,null,null).revision();
    equal(preview(authorized,ranking,50,null,null).dispatchEnabled(),false,"pre-cutover disabled");
    failure(() -> queue(authorized,ranking,revision,Mode.SEND_MISSING,missing.round()),
        CollectionIntegrationException.Reason.DISPATCH_DISABLED);
    activate(owner,cutover);
    equal(preview(authorized,ranking,50,null,null).dispatchEnabled(),true,"active dispatch");

    jdbc.update("insert into collection_integration_message(ranking_id,provider,revision,round_id,remote_message_id) values (?,'DISCORD',?,?,?)",
        ranking,revision,known.round(),KNOWN);
    work(ranking,revision,pending.round(),2,null);
    work(ranking,revision,exhausted.round(),8,null);
    UUID uncertainClaim=UUID.randomUUID();
    work(ranking,revision,uncertain.round(),8,uncertainClaim);
    work(ranking,revision,hidden.round(),0,null);

    Map<UUID,Status> statuses = new HashMap<>();
    UUID cursor = null;
    do {
      Page page = preview(authorized,ranking,2,cursor,null);
      check(page.items().size()<=2,"page must be bounded");
      for (Item item : page.items()) check(statuses.put(item.roundId(),item.status())==null,"duplicate page result");
      cursor=page.nextAfter();
    } while(cursor != null);
    equal(statuses,Map.of(missing.round(),Status.UNSENT,known.round(),Status.SYNCED,
        pending.round(),Status.QUEUED,exhausted.round(),Status.EXHAUSTED,
        uncertain.round(),Status.UNCERTAIN,hidden.round(),Status.CONCEALED),"scoped redacted preview");
    equal(preview(authorized,ranking,50,null,known.entry()).items().stream().map(Item::roundId).toList(),
        List.of(known.round()),"single movie preview");
    equal(preview(authorized,ranking,50,null,other.entry()).items().size(),0,"foreign entry unavailable");
    expect(RankingAccessDeniedException.class,() -> preview(new RankingActor(member,true),ranking,50,null,null));
    expect(RankingAccessDeniedException.class,() -> preview(new RankingActor(outsider,true,true),ranking,50,null,null));
    expect(RankingAccessDeniedException.class,() -> queue(new RankingActor(member,true),ranking,revision,
        Mode.SEND_MISSING,missing.round()));

    Map<UUID,ResultStatus> first=outcomes(queue(authorized,ranking,revision,Mode.SEND_MISSING,
        missing.round(),known.round(),pending.round(),exhausted.round(),uncertain.round(),
        hidden.round(),removed.round(),other.round()));
    equal(first,Map.of(missing.round(),ResultStatus.QUEUED,known.round(),ResultStatus.ALREADY_SYNCED,
        pending.round(),ResultStatus.ALREADY_QUEUED,exhausted.round(),ResultStatus.EXHAUSTED,
        uncertain.round(),ResultStatus.UNCERTAIN,hidden.round(),ResultStatus.CONCEALED_ACCEPTED,
        removed.round(),ResultStatus.NOT_ELIGIBLE,other.round(),ResultStatus.NOT_ELIGIBLE),"partial outcomes");
    equal(queueCount(ranking),5L,"only missing round added");
    long generation = generation(ranking,missing.round());
    equal(queue(authorized,ranking,revision,Mode.SEND_MISSING,missing.round()).items().getFirst().status(),
        ResultStatus.ALREADY_QUEUED,"repeat submit no duplicate");
    equal(generation(ranking,missing.round()),generation,"repeat does not reset existing work");

    equal(queue(authorized,ranking,revision,Mode.REFRESH_EXISTING,known.round()).items().getFirst().status(),
        ResultStatus.QUEUED,"known mapped refresh");
    equal(queue(authorized,ranking,revision,Mode.REFRESH_EXISTING,known.round()).items().getFirst().status(),
        ResultStatus.ALREADY_QUEUED,"coalesced refresh");
    equal(queue(authorized,ranking,revision,Mode.REFRESH_EXISTING,removed.round()).items().getFirst().status(),
        ResultStatus.NOT_ELIGIBLE,"removed refresh");
    equal(queue(authorized,ranking,revision,Mode.RETRY_FAILED,exhausted.round()).items().getFirst().status(),
        ResultStatus.QUEUED,"explicit known-safe retry");
    equal(jdbc.queryForObject("select attempts from collection_integration_refresh where ranking_id=? and round_id=?",Integer.class,ranking,exhausted.round()),0,"redo attempts");
    equal(queue(authorized,ranking,revision,Mode.RETRY_FAILED,uncertain.round()).items().getFirst().status(),
        ResultStatus.UNCERTAIN,"ambiguous creation never retried");
    equal(jdbc.queryForObject("select creation_claim from collection_integration_refresh where ranking_id=? and round_id=?",UUID.class,ranking,uncertain.round()),
        uncertainClaim,"creation reservation preserved");
    equal(queue(authorized,ranking,revision,Mode.RETRY_FAILED,hidden.round()).items().getFirst().status(),
        ResultStatus.NOT_ELIGIBLE,"no concealed status via retry");
    equal(preview(authorized,ranking,50,null,hidden.entry()).items().getFirst().status(),Status.CONCEALED,
        "concealed state remains neutral");

    // No external call: exercise the real dispatch transaction using a synthetic transport.
    jdbc.update("update collection_integration_refresh set due_at=now()+interval '1 day' where ranking_id=?",ranking);
    for (UUID round : List.of(missing.round(),known.round(),hidden.round()))
      jdbc.update("update collection_integration_refresh set due_at=now()-interval '1 second' where ranking_id=? and round_id=?",ranking,round);
    List<Send> sent = new ArrayList<>();
    CollectionDiscordTransport fake = new CollectionDiscordTransport() {
      @Override public Delivery deliver(URI webhook,String messageId,Map<String,Object> body) {
        equal(webhook.toASCIIString(),WEBHOOK,"same configured destination");
        sent.add(new Send(messageId,body));
        return new Delivery(Outcome.SUCCESS,messageId==null?Long.toString(123456789012345680L+sent.size()):messageId);
      }
    };
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),3,"actual transaction drains only due work");
    check(sent.stream().anyMatch(s -> KNOWN.equals(s.messageId())),"known message uses update");
    equal(sent.stream().filter(s -> s.messageId()==null).count(),2L,"no duplicate creation for mapped row");
    Send concealed=sent.stream().filter(s -> s.payload().toString().contains("Hidden")).findFirst().orElseThrow();
    check(!concealed.payload().toString().contains("Synthetic voter") && !concealed.payload().toString().contains("Nota:"),
        "concealed payload no rating or aggregate");
    equal(concealed.payload().get("allowed_mentions"),Map.of("parse",List.of()),"no provider mentions");
    equal(queue(authorized,ranking,revision,Mode.SEND_MISSING,missing.round()).items().getFirst().status(),
        ResultStatus.ALREADY_SYNCED,"delivery persisted, never duplicate create");
    equal(preview(authorized,ranking,50,null,hidden.entry()).items().getFirst().status(),Status.CONCEALED,
        "concealed delivery still redacted");

    // Presentation settings are independent of destination revisions and mappings.
    String role="123456789012345678", otherRole="123456789012345679";
    var options=new CollectionDiscordPresentation(role,"CineKronusBot");
    equal(tx.execute(s->useCase.presentation(authorized,ranking)),new CollectionDiscordPresentation(null,null),"default optional settings");
    expect(RankingAccessDeniedException.class,()->tx.execute(s->useCase.presentation(new RankingActor(member,true),ranking)));
    expect(RankingAccessDeniedException.class,()->tx.execute(s->useCase.configurePresentation(new RankingActor(outsider,true,true),ranking,options)));
    failure(()->tx.execute(s->useCase.presentation(new RankingActor(outsider,true),foreign)),CollectionIntegrationException.Reason.NOT_CONFIGURED);
    long jobsBefore=queueCount(ranking);
    long mappingsBefore=jdbc.queryForObject("select count(*) from collection_integration_message where ranking_id=?",Long.class,ranking);
    byte[] encryptedBefore=jdbc.queryForObject("select encrypted_secret from collection_integration where ranking_id=?",byte[].class,ranking);
    equal(tx.execute(s->useCase.configurePresentation(authorized,ranking,options)),options,"settings saved");
    equal(queueCount(ranking),jobsBefore,"settings do not enqueue");
    equal(jdbc.queryForObject("select count(*) from collection_integration_message where ranking_id=?",Long.class,ranking),mappingsBefore,"known mappings preserved");
    equal(preview(authorized,ranking,50,null,null).revision(),revision,"presentation does not rotate");
    check(Arrays.equals(encryptedBefore,jdbc.queryForObject("select encrypted_secret from collection_integration where ranking_id=?",byte[].class,ranking)),"encrypted destination preserved");
    equal(jdbc.queryForObject("select count(*) from collection_integration_refresh where ranking_id=? and mention_role_id is not null",Long.class,ranking),0L,"old queue not retroactive");

    Film fresh=film(ranking,"New film",false,false);
    jdbc.update("""
        update ranking_movie_entry set added_by_author_id=?,created_at=? where ranking_id=? and entry_id=?
        """,author,OffsetDateTime.parse("2026-12-07T00:01:00Z"),ranking,fresh.entry());
    jdbc.update("update movie set url_image='/synthetic.jpg' where id=(select movie_id from ranking_movie_entry where ranking_id=? and entry_id=?)",ranking,fresh.entry());
    jdbc.update("insert into ranking_movie_rating(ranking_id,round_id,author_id,score,comment,created_at) values (?,?,?,9,'Private review',now())",ranking,fresh.round(),author);
    equal(jdbc.queryForObject("select mention_role_id from collection_integration_refresh where ranking_id=? and round_id=?",String.class,ranking,fresh.round()),role,"new hidden round retains original role through coalesced rating");
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),4,"automatic first delivery");
    var freshBody=sent.getLast().payload();
    equal(freshBody.get("content"),"<@&"+role+">","only configured role mentioned");
    equal(freshBody.get("allowed_mentions"),Map.of("parse",List.of(),"roles",List.of(role)),"explicit role allowlist");
    equal(freshBody.get("username"),"CineKronusBot","new message username");
    check(freshBody.toString().contains("https://www.moviemux.com/movies/collections/"+ranking+"/films/"+fresh.entry()),"contextual link");
    check(freshBody.toString().contains("https://image.tmdb.org/t/p/original/synthetic.jpg"),"canonical poster");
    check(freshBody.toString().contains("Cadastrado por: Synthetic voter")&&freshBody.toString().contains("2026-12-07T00:01:00Z"),"scoped author and timestamp");
    check(!freshBody.toString().contains("Private review")&&!freshBody.toString().contains("Nota:"),"concealed score/comment remain private");
    String freshRemote=jdbc.queryForObject("select remote_message_id from collection_integration_message where ranking_id=? and round_id=?",String.class,ranking,fresh.round());
    jdbc.update("update ranking_movie_round set revealed=true where ranking_id=? and round_id=?",ranking,fresh.round());
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),5,"reveal edit");
    equal(sent.getLast().messageId(),freshRemote,"existing message edit");
    check(!sent.getLast().payload().containsKey("username")&&!sent.getLast().payload().containsKey("content"),"edit does not override username or re-ping");
    equal(sent.getLast().payload().get("allowed_mentions"),Map.of("parse",List.of()),"no update mentions");
    check(sent.getLast().payload().toString().contains("Nota: 9.0")&&sent.getLast().payload().toString().contains("Private review"),"revealed review rendered");

    Film stale=film(ranking,"Role changed pending",true,false);
    tx.execute(s->useCase.configurePresentation(authorized,ranking,new CollectionDiscordPresentation(otherRole,"CineKronusBot")));
    tx.execute(s->useCase.configurePresentation(authorized,ranking,options));
    equal(jdbc.queryForObject("select mention_role_id from collection_integration_refresh where ranking_id=? and round_id=?",String.class,ranking,stale.round()),null,"role change and revert invalidates old role eligibility");
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),6,"stale role work still delivered");
    equal(sent.getLast().payload().get("allowed_mentions"),Map.of("parse",List.of()),"stale role not pinged");

    Film canceled=film(ranking,"Removed before sending",false,false);
    jdbc.update("update ranking_movie_entry set removed_at=now(),removal_token=? where ranking_id=? and entry_id=?",UUID.randomUUID(),ranking,canceled.entry());
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),6,"removal before creation never posts");
    equal(jdbc.queryForObject("select count(*) from collection_integration_refresh where ranking_id=? and round_id=?",Long.class,ranking,canceled.round()),0L,"removed work drained");

    Film restored=film(ranking,"Restored before sending",false,false);
    jdbc.update("update ranking_movie_entry set removed_at=now(),removal_token=? where ranking_id=? and entry_id=?",UUID.randomUUID(),ranking,restored.entry());
    jdbc.update("update ranking_movie_entry set removed_at=null,removal_token=null where ranking_id=? and entry_id=?",ranking,restored.entry());
    new CollectionDiscordRefreshPostgresAdapter(jdbc,tx,fake,KEY).dispatchBatch();
    equal(sent.size(),7,"restoration before creation still delivers ordinary embed");
    equal(sent.getLast().payload().get("allowed_mentions"),Map.of("parse",List.of()),"restoration is not new notification");

    var schedulerDisabled=new CollectionIntegrationsUseCaseImpl(new CollectionIntegrationPostgresAdapter(jdbc,KEY,true,false));
    equal(tx.execute(s->schedulerDisabled.diagnostics(authorized,ranking)).dispatchEnabled(),false,"diagnostics respect global scheduler");
    equal(tx.execute(s->schedulerDisabled.previewDiscordBackfill(authorized,ranking,50,null,null)).dispatchEnabled(),false,"preview respects global scheduler");
    failure(()->tx.execute(s->schedulerDisabled.queueDiscordBackfill(authorized,ranking,revision,List.of(known.round()),Mode.REFRESH_EXISTING)),CollectionIntegrationException.Reason.DISPATCH_DISABLED);
    equal(tx.execute(s->useCase.configurePresentation(authorized,ranking,new CollectionDiscordPresentation(null,null))),new CollectionDiscordPresentation(null,null),"clear options");
    var disabled = new CollectionIntegrationsUseCaseImpl(new CollectionIntegrationPostgresAdapter(jdbc,KEY,false));
    equal(tx.execute(s -> disabled.previewDiscordBackfill(authorized,ranking,50,null,null)).dispatchEnabled(),false,"flag respected");
    failure(() -> tx.execute(s -> disabled.queueDiscordBackfill(authorized,ranking,revision,List.of(known.round()),Mode.REFRESH_EXISTING)),
        CollectionIntegrationException.Reason.DISPATCH_DISABLED);
    tx.executeWithoutResult(s -> useCase.configureDiscord(authorized,ranking,WEBHOOK));
    UUID rotated=preview(authorized,ranking,50,null,null).revision();
    check(!rotated.equals(revision),"rotation changes revision");
    equal(queueCount(ranking),0L,"old revision removed");
    failure(() -> queue(authorized,ranking,revision,Mode.SEND_MISSING,missing.round()),
        CollectionIntegrationException.Reason.STALE_REVISION);
    equal(queueCount(ranking),0L,"stale selection never queues destination");
    jdbc.update("update ranking set archived_at=now() where id=?",ranking);
    equal(preview(authorized,ranking,50,null,null).dispatchEnabled(),false,"archive disabled");
    expect(RankingArchivedReadOnlyException.class,() -> queue(authorized,ranking,rotated,Mode.SEND_MISSING,missing.round()));
    expect(RankingArchivedReadOnlyException.class,()->tx.execute(s->useCase.configurePresentation(authorized,ranking,options)));
  }

  private Page preview(RankingActor owner,UUID ranking,int limit,UUID after,UUID entry) {
    return tx.execute(s->useCase.previewDiscordBackfill(owner,ranking,limit,after,entry));
  }
  private Result queue(RankingActor owner,UUID ranking,UUID revision,Mode mode,UUID... rounds) {
    return tx.execute(s->useCase.queueDiscordBackfill(owner,ranking,revision,List.of(rounds),mode));
  }
  private Map<UUID,ResultStatus> outcomes(Result r) {
    Map<UUID,ResultStatus> values=new HashMap<>();
    for(Outcome out:r.items()) values.put(out.roundId(),out.status());
    return values;
  }
  private long queueCount(UUID ranking) {
    return jdbc.queryForObject("select count(*) from collection_integration_refresh where ranking_id=?",Long.class,ranking);
  }
  private long generation(UUID ranking,UUID round) {
    return jdbc.queryForObject("select generation from collection_integration_refresh where ranking_id=? and round_id=?",Long.class,ranking,round);
  }
  private void work(UUID ranking,UUID revision,UUID round,int attempts,UUID claim) {
    jdbc.update("insert into collection_integration_refresh(ranking_id,provider,revision,round_id,attempts,creation_claim) values (?,'DISCORD',?,?,?,?)",ranking,revision,round,attempts,claim);
  }
  private UUID account() {
    UUID id=UUID.randomUUID();
    jdbc.update("insert into \"user\"(id,created_at,email,name,password) values (?,now(),?,'Synthetic voter','synthetic')",
        id,id+"@example.invalid");
    jdbc.update("insert into user_statistics(user_id,consecutive_failed_login_attempts) values (?,0)",id);
    return id;
  }
  private UUID collection(UUID owner) {
    UUID id=UUID.randomUUID();
    tx.executeWithoutResult(s -> {
      jdbc.update("insert into ranking(id,owner_user_id,visibility,admission,created_at) values (?,?,'PRIVATE','INVITATION',now())",id,owner);
      jdbc.update("insert into ranking_membership(ranking_id,user_id,active,created_at) values (?,?,true,now())",id,owner);
    });
    return id;
  }
  private Film film(UUID ranking,String title,boolean revealed,boolean removed) {
    UUID movie=UUID.randomUUID(),entry=UUID.randomUUID(),round=UUID.randomUUID();
    jdbc.update("insert into movie(id,created_at,description,director,english_title,portuguese_title,legacy_eligible) values (?,now(),'Synthetic','Synthetic',?,?,false)",movie,title,title);
    if(removed) jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at,removed_at,removal_token) values (?,?,?,now(),now(),?)",ranking,entry,movie,UUID.randomUUID());
    else jdbc.update("insert into ranking_movie_entry(ranking_id,entry_id,movie_id,created_at) values (?,?,?,now())",ranking,entry,movie);
    jdbc.update("insert into ranking_movie_round(ranking_id,entry_id,round_id,round_number,created_at,revealed) values (?,?,?,1,now(),?)",ranking,entry,round,revealed);
    return new Film(entry,round);
  }
  private void activate(UUID owner,UUID ranking) {
    tx.executeWithoutResult(s -> {
      jdbc.update("""
          insert into legacy_ranking_migration(migration_key,ranking_id,owner_user_id,algorithm_version,
            source_fingerprint,target_fingerprint,source_users,source_movies,source_ratings,completed_at)
          values ('legacy-movies-v1',?,?,1,repeat('a',64),repeat('b',64),1,0,0,now())
          """,ranking,owner);
      jdbc.update("""
          update legacy_board_cutover set phase='FENCED',owner_user_id=?,ranking_id=?,
            runtime_roles_digest=repeat('c',64),fenced_at=now() where singleton
          """,owner,ranking);
      jdbc.update("update legacy_board_cutover set phase='ACTIVE',activated_at=now() where singleton");
    });
  }
  private static void failure(Runnable action,CollectionIntegrationException.Reason reason) {
    try { action.run(); throw new AssertionError("Expected failure: "+reason); }
    catch(CollectionIntegrationException rejected) { equal(rejected.reason(),reason,"failure reason"); }
  }
  private static void expect(Class<? extends RuntimeException> type,Runnable action) {
    try { action.run(); throw new AssertionError("Expected "+type.getName()); }
    catch(RuntimeException rejected) { if(!type.isInstance(rejected)) throw rejected; }
  }
  private static void check(boolean ok,String label) { if(!ok) throw new AssertionError(label); }
  private static void equal(Object actual,Object expected,String label) {
    if(!Objects.equals(actual,expected)) throw new AssertionError(label+" expected="+expected+" actual="+actual);
  }
}
