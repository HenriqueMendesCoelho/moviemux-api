package com.moviemux.rankingcontent.adapter.repository.postgres;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.avatar.domain.AvatarPath;
import com.moviemux.avatar.domain.AvatarAvailability;

import com.moviemux.rankingcontent.domain.model.CollectionLibraryView.*;
import com.moviemux.rankingcontent.domain.port.CollectionLibrary;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CollectionLibraryPostgresAdapter implements CollectionLibrary {
  private final NamedParameterJdbcTemplate jdbc;
  private final AvatarAvailability avatarEnabled;
  @org.springframework.beans.factory.annotation.Autowired
  public CollectionLibraryPostgresAdapter(NamedParameterJdbcTemplate jdbc,AvatarAvailability avatarEnabled){this.jdbc=jdbc;this.avatarEnabled=avatarEnabled;}
  public CollectionLibraryPostgresAdapter(NamedParameterJdbcTemplate jdbc){this(jdbc,()->false);}
  private static final String ALLOWED="""
      select r.id from ranking r join ranking_membership m on m.ranking_id=r.id and m.user_id=:actor and m.active
      join user_statistics s on s.user_id=m.user_id and s.consecutive_failed_login_attempts<10
      where r.id=:collection and (r.owner_user_id=:actor or exists (
        select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
      """;
  private static final String ENTRIES="""
      from ranking_movie_entry e join movie m on m.id=e.movie_id
      where e.ranking_id=:collection and e.removed_at is null
      """;
  private static final String METADATA="""
      e.entry_id,e.movie_id,m.tmdb_id,m.original_title,m.english_title,m.portuguese_title,m.url_image,
      m.release_date,m.runtime,e.created_at
      """;
  // Rating rows of hidden or unknown rounds are not inputs to any count, score or ordering.
  private static final String AGGREGATES="""
      , score as (
        select t.entry_id,coalesce(sum(n.score::numeric) filter(where t.revealed is true),0) total,
          count(n.score) filter(where t.revealed is true) votes,
          bool_or(t.revealed is not true) partial,count(distinct t.round_id) round_count
        from ranking_movie_round t join filtered f on f.entry_id=t.entry_id
        left join ranking_movie_rating n on n.ranking_id=t.ranking_id and n.round_id=t.round_id and t.revealed is true
        where t.ranking_id=:collection group by t.entry_id
      ), projected as (
        select f.*,coalesce(s.total,0) rating_total,coalesce(s.votes,0) rating_votes,
          coalesce(s.partial,false) partial,coalesce(s.round_count,0) round_count,
          case when s.votes>0 then s.total/s.votes end mean
        from filtered f left join score s on s.entry_id=f.entry_id
      )
      """;
  private static final String ROUND_PROJECTION="""
      select t.round_id,t.round_number,t.description,t.created_at,t.updated_at,t.revealed,
        (t.revealed is false and r.archived_at is null and
      """+ManuallyRevealRoundPostgresAdapter.ENTITLEMENT+"""
        ) as can_reveal
      from ranking_movie_round t join ranking_movie_entry e on e.ranking_id=t.ranking_id and e.entry_id=t.entry_id
      join ranking r on r.id=e.ranking_id
      left join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
      where t.ranking_id=:collection and t.entry_id=:entry and e.removed_at is null
      """;
  private boolean allowed(Map<String,Object> params){
    return Boolean.TRUE.equals(jdbc.queryForObject("select exists ("+ALLOWED+")",params,Boolean.class));
  }
  private Map<String,Object> scope(UUID collection,UUID actor){
    Map<String,Object> result=new HashMap<>();result.put("collection",collection);result.put("actor",actor);return result;
  }
  @Override public Optional<Page> browse(UUID collection,UUID actor,Query query){
    var params=scope(collection,actor);
    if(!allowed(params))return Optional.empty();
    var where=new StringBuilder(ENTRIES);
    String title=query.title().strip();
    if(!title.isEmpty()){
      String[] terms=title.split("\\s+");
      for(int i=0;i<terms.length;i++){
        String key="term"+i;
        params.put(key,terms[i]);
        where.append(" and (position(lower(:").append(key).append(") in lower(coalesce(m.portuguese_title,'')))>0 or position(lower(:")
            .append(key).append(") in lower(coalesce(m.english_title,'')))>0 or position(lower(:")
            .append(key).append(") in lower(coalesce(m.original_title,'')))>0)");
      }
    }
    if(!query.genres().isEmpty()){
      params.put("genres",query.genres());params.put("genreCount",query.genres().size());
      where.append(" and (select count(distinct mg.genre_id) from movies_genres mg where mg.movie_id=m.id and mg.genre_id in (:genres))=:genreCount");
    }
    long total=jdbc.queryForObject("select count(*) "+where,params,Long.class);
    params.put("limit",query.size());params.put("offset",(query.page()-1L)*query.size());
    String sortTitle=query.portuguese()?"lower(coalesce(portuguese_title,english_title,original_title,''))":"lower(coalesce(english_title,original_title,portuguese_title,''))";
    String order=switch(query.order()){
      case TITLE_ASC -> sortTitle+" asc";
      case TITLE_DESC -> sortTitle+" desc";
      case RELEASE_ASC -> "release_date asc nulls last,"+sortTitle+" asc";
      case RELEASE_DESC -> "release_date desc nulls last,"+sortTitle+" asc";
      case RATING_ASC -> "mean asc nulls last,"+sortTitle+" asc";
      case RATING_DESC -> "mean desc nulls last,"+sortTitle+" asc";
      case ADDED_ASC -> "created_at asc,"+sortTitle+" asc";
      case ADDED_DESC -> "created_at desc,"+sortTitle+" asc";
      case RUNTIME_ASC -> "runtime asc nulls last,"+sortTitle+" asc";
      case RUNTIME_DESC -> "runtime desc nulls last,"+sortTitle+" asc";
    };
    var items=jdbc.query("with filtered as (select "+METADATA+where+")"+AGGREGATES+
        " select * from projected order by "+order+",entry_id limit :limit offset :offset",params,(rs,n)->card(rs));
    var genres=jdbc.query("""
        select distinct g.id,g.name,g.tmdb_id from ranking_movie_entry e
        join movies_genres mg on mg.movie_id=e.movie_id join movie_genre g on g.id=mg.genre_id
        where e.ranking_id=:collection and e.removed_at is null order by g.name,g.id
        """,params,(rs,n)->genre(rs));
    return Optional.of(new Page(items,total,genres));
  }
  @Override public Optional<Detail> detail(UUID collection,UUID actor,UUID entry){
    var params=scope(collection,actor);params.put("entry",entry);
    if(!allowed(params))return Optional.empty();
    var films=jdbc.query("with filtered as (select "+METADATA+
        ",m.description,m.description_en,m.director,m.imdb_id,m.portuguese_url_trailer,m.english_url_trailer,e.entry_description "+ENTRIES+
        " and e.entry_id=:entry)"+AGGREGATES+" select * from projected",params,(rs,n)->new Detail(card(rs),
        rs.getString("description"),rs.getString("director"),rs.getString("imdb_id"),
        rs.getString("portuguese_url_trailer"),rs.getString("english_url_trailer"),List.of(),false,null,null,null,false,rs.getString("entry_description"),false,null,null,rs.getString("description_en")));
    if(films.isEmpty())return Optional.empty();
    var f=films.getFirst();params.put("movie",f.film().movieId());
    var genres=jdbc.query("select distinct g.id,g.name,g.tmdb_id from movies_genres mg join movie_genre g on g.id=mg.genre_id where mg.movie_id=:movie order by g.name,g.id",params,(rs,n)->genre(rs));
    boolean repeat=Boolean.TRUE.equals(jdbc.queryForObject("select repeat_rounds_enabled from ranking where id=:collection",params,Boolean.class));
    var latest=jdbc.query(ROUND_PROJECTION+" order by t.round_number desc limit 1",params,
        (rs,n)->new RoundPreview(rs.getObject("round_id",UUID.class),rs.getLong("round_number"),rs.getString("description"),
            rs.getObject("created_at",OffsetDateTime.class),rs.getObject("updated_at",OffsetDateTime.class),rs.getObject("revealed",Boolean.class),rs.getBoolean("can_reveal")))
        .stream().findFirst().orElse(null);
    var creator=jdbc.query("""
        select coalesce(m.membership_id,a.deleted_public_code) public_code,
          case when position('@' in u.name)=0 then u.name end display_name,
          a.account_id is null deleted,xp.xp_units badge_xp,coalesce(lb.granted,false) badge_legacy,av.version avatar_version
        from ranking_movie_entry e
        join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
        left join "user" u on u.id=a.account_id
        left join progression_account xp on xp.account_id=u.id
        left join progression_legacy_badge lb on lb.account_id=u.id
        left join user_profile_avatar av on av.account_id=u.id
      and exists(select 1 from user_statistics avatar_status where avatar_status.user_id=u.id and avatar_status.consecutive_failed_login_attempts<10)
      and not exists(select 1 from friendship_pair blocked where blocked.low_id=least(:actor,u.id)
        and blocked.high_id=greatest(:actor,u.id) and (blocked.low_blocked or blocked.high_blocked))
        left join ranking_membership m on m.ranking_id=a.ranking_id and m.user_id=a.account_id
        where e.ranking_id=:collection and e.entry_id=:entry and e.removed_at is null
        """,params,(rs,n)->new AddedBy(rs.getString("display_name"),rs.getObject("public_code",UUID.class),
          rs.getBoolean("deleted"),DisplayProgressionBadge.project(rs.getString("display_name"),rs.getBigDecimal("badge_xp"),rs.getBoolean("badge_legacy")),avatarEnabled.enabled()?AvatarPath.of(rs.getObject("avatar_version",UUID.class),rs.getString("display_name")):null)).stream().findFirst().orElse(new AddedBy(null,null,false,null,null));
    boolean canEdit=Boolean.TRUE.equals(jdbc.queryForObject("""
        select exists(select 1 from ranking_movie_entry e join ranking r on r.id=e.ranking_id
          left join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
          where e.ranking_id=:collection and e.entry_id=:entry and e.removed_at is null and r.archived_at is null
            and (r.owner_user_id=:actor or (a.account_id=:actor and exists(
              select 1 from ranking_membership_grant g where g.ranking_id=:collection and g.user_id=:actor and g.capability='ADD_ENTRY'))))
        """,params,Boolean.class));
    return Optional.of(new Detail(f.film(),f.description(),f.director(),f.imdbId(),f.portugueseUrlTrailer(),
        f.englishUrlTrailer(),genres,repeat,latest,creator.displayName(),creator.publicCode(),creator.deleted(),f.entryDescription(),canEdit,creator.badge(),creator.avatarUrl(),f.descriptionEn()));
  }
  @Override public Optional<RoundPage> rounds(UUID collection,UUID actor,UUID entry,Long before,int limit){
    var params=scope(collection,actor);params.put("entry",entry);params.put("before",before);params.put("maxRows",limit+1);
    if(!allowed(params)||!Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from ranking_movie_entry where ranking_id=:collection and entry_id=:entry and removed_at is null)",params,Boolean.class)))return Optional.empty();
    var items=jdbc.query(ROUND_PROJECTION+"""
        and (cast(:before as bigint) is null or t.round_number<cast(:before as bigint))
        order by t.round_number desc limit :maxRows
        """,params,(rs,n)->new RoundPreview(rs.getObject("round_id",UUID.class),rs.getLong("round_number"),rs.getString("description"),
            rs.getObject("created_at",OffsetDateTime.class),rs.getObject("updated_at",OffsetDateTime.class),rs.getObject("revealed",Boolean.class),rs.getBoolean("can_reveal")));
    Long next=items.size()>limit?items.get(limit-1).number():null;
    return Optional.of(new RoundPage(items.subList(0,Math.min(limit,items.size())),next));
  }
  private record AddedBy(String displayName,UUID publicCode,boolean deleted,DisplayProgressionBadge badge,String avatarUrl) {}
  private Genre genre(ResultSet rs)throws SQLException{
    return new Genre(rs.getLong("id"),rs.getString("name"),rs.getObject("tmdb_id",Long.class));
  }
  private Card card(ResultSet rs)throws SQLException{
    return new Card(rs.getObject("entry_id",UUID.class),rs.getObject("movie_id",UUID.class),
        rs.getObject("tmdb_id",Long.class),rs.getString("original_title"),rs.getString("english_title"),
        rs.getString("portuguese_title"),rs.getString("url_image"),rs.getObject("release_date",LocalDate.class),
        rs.getObject("runtime",Integer.class),rs.getObject("created_at",OffsetDateTime.class),
        rs.getBigDecimal("rating_total").toBigIntegerExact().toString(),Long.toString(rs.getLong("rating_votes")),
        rs.getBoolean("partial"),rs.getLong("round_count"));
  }
}
