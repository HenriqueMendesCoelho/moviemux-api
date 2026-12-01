package com.moviemux.wishlist.adapter.repository.postgres;

import com.moviemux.wishlist.domain.exception.WishlistIntersectionFailure;
import static com.moviemux.wishlist.domain.exception.WishlistIntersectionFailure.Reason.*;
import com.moviemux.wishlist.domain.model.WishlistIntersection.*;
import java.util.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** Own watchlist and current contextual movie READ are the only scope; no legacy/rating rows. */
@Repository
public class WishlistIntersectionPostgres {
  private final NamedParameterJdbcTemplate jdbc;
  public WishlistIntersectionPostgres(NamedParameterJdbcTemplate jdbc){this.jdbc=jdbc;}
  private static final String CURRENT_READ="""
    from ranking r
    join ranking_membership member on member.ranking_id=r.id and member.user_id=:actor and member.active
    join user_statistics stats on stats.user_id=:actor and stats.consecutive_failed_login_attempts<10
    where r.id=:collection and (r.owner_user_id=:actor or exists(
      select 1 from ranking_membership_grant g where g.ranking_id=r.id and g.user_id=:actor and g.capability='READ'))
    """;
  private static final String MATCH="""
    from movie_wishlist_user_wishlist w
    join movie m on m.tmdb_id=w.movie_id
    join ranking_movie_entry e on e.movie_id=m.id and e.ranking_id=:collection and e.removed_at is null
    where w.wishlist_id=:watchlist and w.movie_id between 1 and 2147483647
    """;
  private static WishlistIntersectionFailure fail(WishlistIntersectionFailure.Reason reason){return new WishlistIntersectionFailure(reason);}
  private MapSqlParameterSource scope(UUID actor,UUID collection,UUID watchlist){
    return new MapSqlParameterSource().addValue("actor",actor).addValue("collection",collection).addValue("watchlist",watchlist);
  }
  @Transactional(readOnly=true)
  public Page list(UUID actor,UUID collection,UUID watchlist,int after,int limit){
    if(after<0||limit<1||limit>100)throw fail(INVALID);
    var p=scope(actor,collection,watchlist).addValue("after",after).addValue("limit",limit+1);
    // Single statement establishes authorization and results from the same snapshot;
    // a proven empty scope returns a sentinel, not an indistinguishable denied query.
    var rows=jdbc.query("""
      with scope as (
        select r.id
      """+CURRENT_READ+"""
        and exists(select 1 from user_wishlist w where w.id=:watchlist and w.user_id=:actor)
      ), matches as (
        select w.movie_id
      """+MATCH+"""
        and w.movie_id>:after order by w.movie_id limit :limit
      )
      select matches.movie_id from scope left join matches on true order by matches.movie_id
      """,p,(r,i)->r.getObject("movie_id",Long.class));
    if(rows.isEmpty())throw fail(NOT_FOUND);
    var ids=rows.stream().filter(Objects::nonNull).map(Math::toIntExact).toList();
    var visible=ids.stream().limit(limit).map(Item::new).toList();
    return new Page(visible,ids.size()>limit?visible.getLast().tmdbId():null);
  }
  @Transactional
  public Removal remove(UUID actor,UUID collection,UUID watchlist,List<Integer> selected){
    if(selected==null||selected.isEmpty()||selected.size()>100||selected.stream().anyMatch(id->id==null||id<=0)||
       new HashSet<>(selected).size()!=selected.size())throw fail(INVALID);
    var p=scope(actor,collection,watchlist).addValue("ids",selected);
    // Collection lock precedes account/membership checks as in entry/grant mutations.
    if(jdbc.queryForList("select id from ranking where id=:collection for update",p,UUID.class).isEmpty())throw fail(NOT_FOUND);
    if(jdbc.queryForList("""
        select u.id from "user" u join user_statistics s on s.user_id=u.id
        where u.id=:actor and s.consecutive_failed_login_attempts<10 for key share of u for share of s
        """,p,UUID.class).isEmpty())throw fail(NOT_FOUND);
    if(jdbc.queryForList("select r.id "+CURRENT_READ+" for share of member",p,UUID.class).isEmpty())throw fail(NOT_FOUND);
    // Existing wishlist add/update/delete lock this row before changing junctions.
    if(jdbc.queryForList("select id from user_wishlist where id=:watchlist and user_id=:actor for update",p,UUID.class).isEmpty())throw fail(NOT_FOUND);
    var matches=jdbc.queryForList("select w.movie_id "+MATCH+
        " and w.movie_id in (:ids) order by w.movie_id for share of m",p,Long.class);
    if(matches.size()!=selected.size())throw fail(STALE);
    int deleted=jdbc.update("delete from movie_wishlist_user_wishlist where wishlist_id=:watchlist and movie_id in (:ids)",p);
    if(deleted!=selected.size())throw fail(STALE);
    // Stable remaining order; old equal/null order values have deterministic movie-id ties.
    jdbc.update("""
      with ordered as (
        select movie_id,row_number() over(order by wishlist_order asc nulls last,movie_id)::integer as position
        from movie_wishlist_user_wishlist where wishlist_id=:watchlist
      )
      update movie_wishlist_user_wishlist w set wishlist_order=o.position from ordered o
      where w.wishlist_id=:watchlist and w.movie_id=o.movie_id and w.wishlist_order is distinct from o.position
      """,p);
    if(jdbc.update("update user_wishlist set updated_at=clock_timestamp() where id=:watchlist and user_id=:actor",p)!=1)throw fail(STALE);
    return new Removal(selected,deleted);
  }
}
