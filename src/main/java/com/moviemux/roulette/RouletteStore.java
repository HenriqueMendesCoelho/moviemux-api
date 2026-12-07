package com.moviemux.roulette;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(isolation=Isolation.SERIALIZABLE)
public class RouletteStore {
  public enum Rule { ALL, ALL_PUBLIC, SELECTED }
  public enum State { INVITED, READY, LEFT }
  public static final int PARTICIPANTS=30, LISTS=30, POOL=90_000, SPINS=200;
  public static class Missing extends RuntimeException {}
  public static class Conflict extends RuntimeException {}
  public static class Invalid extends RuntimeException {}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Summary(UUID id,Rule rule,boolean host,State state,OffsetDateTime expiresAt){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Lobby(boolean canCreate,List<Summary> events){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Member(UUID membershipId,String name){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record MemberPage(List<Member> items,UUID nextCursor){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record OwnList(UUID id,String name,boolean shareable){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Participant(UUID membershipId,String name,State state,boolean host){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Winner(long tmdbId,String title,String titleEnglish,String posterPath,int revision){}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Room(UUID id,Rule rule,boolean host,State state,int revision,int readyCount,
      OffsetDateTime expiresAt,List<Participant> participants,List<UUID> selectedLists,Winner winner){}
  private record Event(UUID id,UUID host,Rule rule,int revision,int cycle,OffsetDateTime expiresAt){}
  private record Contribution(UUID id,boolean shareable){}
  private record Film(long id,String title,String english,String path){}
  private final NamedParameterJdbcTemplate jdbc;
  private final SecureRandom random=new SecureRandom();
  public RouletteStore(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}

  // The owner has local authority implicitly, but no global role overrides a collection boundary.
  private static final String ACCESS="""
      select m.user_id,m.membership_id,m.user_id=r.owner_user_id or exists(
        select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=m.user_id and g.capability='CREATE_ROULETTE_EVENT') can_create
      from ranking r join ranking_membership m on m.ranking_id=r.id and m.active
      join user_statistics auth on auth.user_id=m.user_id and auth.consecutive_failed_login_attempts<10
      where r.id=:collection and r.archived_at is null
        and (m.user_id=r.owner_user_id or exists(select 1 from ranking_membership_grant g
          where g.ranking_id=r.id and g.user_id=m.user_id and g.capability='READ'))
      """;
  private Map<String,Object> scope(UUID collection,UUID actor){return Map.of("collection",collection,"actor",actor);}
  private boolean access(UUID collection,UUID actor,boolean requireCreate){
    var result=jdbc.query(ACCESS+" and m.user_id=:actor",scope(collection,actor),(r,i)->r.getBoolean("can_create"));
    return !result.isEmpty() && (!requireCreate || result.getFirst());
  }
  private void requireAccess(UUID collection,UUID actor,boolean create){
    if(!access(collection,actor,create))throw new Missing();
  }
  private void lock(UUID collection){
    if(jdbc.queryForList("select id from ranking where id=:collection and archived_at is null for update",
        Map.of("collection",collection),UUID.class).isEmpty())throw new Missing();
  }
  private Event event(UUID collection,UUID id,UUID actor,boolean write,boolean hostOnly){
    if(write)lock(collection);
    requireAccess(collection,actor,false);
    var result=jdbc.query("""
      select e.id,e.host_id,e.rule,e.revision,e.cycle,e.expires_at from roulette_event e
      join roulette_participant p on p.event_id=e.id and p.account_id=:actor and p.state<>'LEFT'
      where e.id=:id and e.ranking_id=:collection and e.closed_at is null
        and e.expires_at>statement_timestamp()
      """+(write?" for update of e":""),Map.of("collection",collection,"id",id,"actor",actor),
      (r,i)->new Event(r.getObject("id",UUID.class),r.getObject("host_id",UUID.class),Rule.valueOf(r.getString("rule")),
        r.getInt("revision"),r.getInt("cycle"),r.getObject("expires_at",OffsetDateTime.class)));
    if(result.isEmpty())throw new Missing();
    var e=result.getFirst();
    if((hostOnly&&!e.host.equals(actor))||!access(collection,e.host,true))throw new Missing();
    return e;
  }
  private static String safeName(String name){
    if(name==null||name.isBlank()||name.contains("@")||name.codePoints().anyMatch(Character::isISOControl))return "MovieMux";
    return name.codePointCount(0,name.length())>150?name.substring(0,name.offsetByCodePoints(0,150)):name;
  }
  private static String safeTitle(String title){
    if(title==null)return null;
    String sanitized=title.replaceAll("\\p{Cntrl}"," ").strip();
    return sanitized.isBlank()?null:sanitized;
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Lobby lobby(UUID collection,UUID actor){
    requireAccess(collection,actor,false);
    // A revoked host cannot expose the event to any invited members, and a collection has at most 10 open rooms.
    var rows=jdbc.query("""
      select e.id,e.rule,e.host_id=p.account_id host,p.state,e.expires_at,e.host_id
      from roulette_event e join roulette_participant p on p.event_id=e.id and p.account_id=:actor and p.state<>'LEFT'
      where e.ranking_id=:collection and e.closed_at is null and e.expires_at>statement_timestamp()
      order by e.created_at desc,e.id limit 10
      """,scope(collection,actor),(r,i)->Map.entry(r.getObject("host_id",UUID.class),
      new Summary(r.getObject("id",UUID.class),Rule.valueOf(r.getString("rule")),r.getBoolean("host"),
        State.valueOf(r.getString("state")),r.getObject("expires_at",OffsetDateTime.class))));
    return new Lobby(access(collection,actor,true),rows.stream().filter(row->access(collection,row.getKey(),true)).map(Map.Entry::getValue).toList());
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public MemberPage candidates(UUID collection,UUID actor,UUID after){
    requireAccess(collection,actor,true);
    var rows=jdbc.query("with eligible as ("+ACCESS+"""
      ) select eligible.membership_id,u.name from eligible join "user" u on u.id=eligible.user_id
      where eligible.user_id<>:actor and (cast(:after as uuid) is null or eligible.membership_id>cast(:after as uuid))
      order by eligible.membership_id limit 51
      """,new MapSqlParameterSource().addValue("collection",collection).addValue("actor",actor).addValue("after",after),
      (r,i)->new Member(r.getObject("membership_id",UUID.class),safeName(r.getString("name"))));
    var items=rows.stream().limit(50).toList();
    return new MemberPage(items,rows.size()>50?items.getLast().membershipId:null);
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public List<OwnList> lists(UUID collection,UUID actor){
    requireAccess(collection,actor,false);
    return ownLists(actor);
  }
  private List<OwnList> ownLists(UUID actor){
    var items=jdbc.query("""
      select id,name,shareable from user_wishlist where user_id=:actor order by id limit 31
      """,Map.of("actor",actor),(r,i)->new OwnList(r.getObject("id",UUID.class),safeName(r.getString("name")),r.getBoolean("shareable")));
    if(items.size()>LISTS)throw new Conflict();
    return items;
  }
  public Room create(UUID collection,UUID actor,Rule rule,List<UUID> invitees){
    if(rule==null||invitees==null||invitees.size()>=PARTICIPANTS||invitees.stream().anyMatch(Objects::isNull)
        ||new HashSet<>(invitees).size()!=invitees.size())throw new Invalid();
    lock(collection);requireAccess(collection,actor,true);
    var p=scope(collection,actor);
    jdbc.update("delete from roulette_event where ranking_id=:collection and expires_at<=statement_timestamp()",p);
    if(jdbc.queryForObject("select count(*) from roulette_event where ranking_id=:collection and closed_at is null",p,Long.class)>=10
      ||jdbc.queryForObject("select count(*) from roulette_event where ranking_id=:collection",p,Long.class)>=100)throw new Conflict();
    List<UUID> accounts=invitees.isEmpty()?List.of():jdbc.queryForList("with eligible as ("+ACCESS+"""
      ) select user_id from eligible where membership_id in (:invitees) and user_id<>:actor
      """,new MapSqlParameterSource(p).addValue("invitees",invitees),UUID.class);
    if(accounts.size()!=invitees.size())throw new Missing();
    UUID id=jdbc.queryForObject("insert into roulette_event(ranking_id,host_id,rule) values(:collection,:actor,:rule) returning id",
      new MapSqlParameterSource(p).addValue("rule",rule.name()),UUID.class);
    var members=new ArrayList<>(accounts);members.add(actor);
    jdbc.batchUpdate("insert into roulette_participant(event_id,account_id) values(:id,:account)",
      members.stream().map(account->new MapSqlParameterSource().addValue("id",id).addValue("account",account)).toArray(MapSqlParameterSource[]::new));
    return room(collection,event(collection,id,actor,false,false),actor);
  }
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public Room get(UUID collection,UUID id,UUID actor){return room(collection,event(collection,id,actor,false,false),actor);}
  private State state(UUID event,UUID actor){
    return State.valueOf(jdbc.queryForObject("select state from roulette_participant where event_id=:id and account_id=:actor",
      Map.of("id",event,"actor",actor),String.class));
  }
  private List<Contribution> contribution(UUID id,UUID actor){
    return jdbc.query("select list_id,was_shareable from roulette_contribution where event_id=:id and account_id=:actor order by list_id",
      Map.of("id",id,"actor",actor),(r,i)->new Contribution(r.getObject("list_id",UUID.class),r.getBoolean("was_shareable")));
  }
  private Room room(UUID collection,Event e,UUID actor){
    State ownState=state(e.id,actor);
    boolean preview=!e.host.equals(actor)&&ownState==State.INVITED;
    var participants=jdbc.query("with eligible as ("+ACCESS+"""
      ) select eligible.membership_id,u.name,p.state,p.account_id=e.host_id host
      from roulette_participant p join roulette_event e on e.id=p.event_id
      join eligible on eligible.user_id=p.account_id join "user" u on u.id=p.account_id
      where p.event_id=:id and p.state<>'LEFT' and (not :preview or p.account_id=e.host_id or p.account_id=:actor)
      order by host desc,eligible.membership_id
      """,new MapSqlParameterSource().addValue("collection",collection).addValue("id",e.id).addValue("preview",preview).addValue("actor",actor),
      (r,i)->new Participant(r.getObject("membership_id",UUID.class),safeName(r.getString("name")),State.valueOf(r.getString("state")),r.getBoolean("host")));
    var winners=preview?List.<Winner>of():jdbc.query("select tmdb_id,title,title_english,poster_path,revision from roulette_draw where event_id=:id and revision=:revision",
      Map.of("id",e.id,"revision",e.revision),
      (r,i)->new Winner(r.getLong("tmdb_id"),r.getString("title"),r.getString("title_english"),r.getString("poster_path"),r.getInt("revision")));
    return new Room(e.id,e.rule,e.host.equals(actor),ownState,preview?0:e.revision,
      (int)participants.stream().filter(p->p.state==State.READY).count(),e.expiresAt,participants,
      contribution(e.id,actor).stream().map(Contribution::id).toList(),winners.isEmpty()?null:winners.getFirst());
  }
  private List<Contribution> eligible(UUID actor,Rule rule,List<UUID> selected){
    var lists=ownLists(actor);
    var ids=new HashSet<>(selected);
    return lists.stream().filter(l->switch(rule){case ALL->true;case ALL_PUBLIC->l.shareable;case SELECTED->ids.contains(l.id);})
      .map(l->new Contribution(l.id,l.shareable)).toList();
  }
  public Room consent(UUID collection,UUID id,UUID actor,boolean accepted,List<UUID> selected){
    if(!accepted||selected==null||selected.size()>LISTS||selected.stream().anyMatch(Objects::isNull)
       ||new HashSet<>(selected).size()!=selected.size())throw new Invalid();
    var e=event(collection,id,actor,true,false);
    var rows=eligible(actor,e.rule,selected);
    if(rows.isEmpty()||!new HashSet<>(rows.stream().map(Contribution::id).toList()).equals(new HashSet<>(selected)))throw new Conflict();
    var p=Map.of("id",id,"actor",actor);
    jdbc.update("delete from roulette_contribution where event_id=:id and account_id=:actor",p);
    jdbc.batchUpdate("insert into roulette_contribution(event_id,account_id,list_id,was_shareable) values(:id,:actor,:list,:shared)",
      rows.stream().map(row->new MapSqlParameterSource(p).addValue("list",row.id).addValue("shared",row.shareable)).toArray(MapSqlParameterSource[]::new));
    jdbc.update("update roulette_participant set state='READY' where event_id=:id and account_id=:actor",p);
    return room(collection,e,actor);
  }
  public void leave(UUID collection,UUID id,UUID actor){
    var e=event(collection,id,actor,true,false);
    if(e.host.equals(actor))throw new Conflict();
    var p=Map.of("id",id,"actor",actor);
    jdbc.update("delete from roulette_contribution where event_id=:id and account_id=:actor",p);
    jdbc.update("update roulette_participant set state='LEFT' where event_id=:id and account_id=:actor",p);
  }
  public void close(UUID collection,UUID id,UUID actor){
    event(collection,id,actor,true,true);
    jdbc.update("update roulette_event set closed_at=statement_timestamp() where id=:id",Map.of("id",id));
  }
  public Room spin(UUID collection,UUID id,UUID actor,int expectedRevision){
    var e=event(collection,id,actor,true,true);
    if(expectedRevision!=e.revision||e.revision>=SPINS||state(id,actor)!=State.READY)throw new Conflict();
    var participants=jdbc.queryForList("with eligible as ("+ACCESS+"""
      ) select p.account_id from roulette_participant p join eligible on eligible.user_id=p.account_id
      where p.event_id=:id and p.state='READY' order by p.account_id
      """,Map.of("collection",collection,"id",id),UUID.class);
    if(participants.isEmpty()||participants.size()>PARTICIPANTS)throw new Conflict();
    var ids=new ArrayList<UUID>();
    for(var account:participants){
      var prior=contribution(id,account);
      var current=eligible(account,e.rule,prior.stream().map(Contribution::id).toList());
      if(prior.isEmpty()||!new HashSet<>(prior).equals(new HashSet<>(current)))throw new Conflict();
      ids.addAll(prior.stream().map(Contribution::id).toList());
    }
    var films=jdbc.query("""
      select distinct m.tmdb_id,m.title,m.title_english,m.url_image
      from movie_wishlist m join movie_wishlist_user_wishlist w on w.movie_id=m.tmdb_id
      where w.wishlist_id in (:ids) and m.tmdb_id>0 order by m.tmdb_id limit 90001
      """,Map.of("ids",ids),(r,i)->new Film(r.getLong("tmdb_id"),r.getString("title"),r.getString("title_english"),r.getString("url_image")));
    if(films.isEmpty()||films.size()>POOL)throw new Conflict();
    int cycle=e.cycle;
    var used=new HashSet<>(jdbc.queryForList("select tmdb_id from roulette_draw where event_id=:id and cycle=:cycle",
      Map.of("id",id,"cycle",cycle),Long.class));
    var remaining=films.stream().filter(f->!used.contains(f.id)).toList();
    if(remaining.isEmpty()){cycle++;remaining=films;}
    Film winner=remaining.get(random.nextInt(remaining.size()));
    int revision=e.revision+1;
    String path=winner.path!=null&&winner.path.matches("/[A-Za-z0-9._-]{1,180}")?winner.path:null;
    jdbc.update("insert into roulette_draw(event_id,revision,cycle,tmdb_id,title,title_english,poster_path) values(:id,:revision,:cycle,:movie,:title,:english,:path)",
      new MapSqlParameterSource().addValue("id",id).addValue("revision",revision).addValue("cycle",cycle).addValue("movie",winner.id)
        .addValue("title",safeTitle(winner.title)).addValue("english",safeTitle(winner.english)).addValue("path",path));
    jdbc.update("update roulette_event set revision=:revision,cycle=:cycle where id=:id",Map.of("id",id,"revision",revision,"cycle",cycle));
    return room(collection,new Event(id,e.host,e.rule,revision,cycle,e.expiresAt),actor);
  }
}
