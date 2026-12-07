package com.moviemux.ranking.adapter.repository.postgres;

import com.moviemux.ranking.adapter.repository.rest.CollectionDiscordTransport;
import com.moviemux.ranking.domain.port.DispatchCollectionIntegrationRefresh;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import java.util.regex.Pattern;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class CollectionDiscordRefreshPostgresAdapter implements DispatchCollectionIntegrationRefresh {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final CollectionDiscordTransport transport;
  private final String key;
  public CollectionDiscordRefreshPostgresAdapter(JdbcTemplate jdbc,TransactionTemplate tx,
      CollectionDiscordTransport transport,@Value("${MOVIEMUX_COLLECTION_INTEGRATION_KEY:}") String key) {
    this.jdbc=jdbc;this.tx=tx;this.transport=transport;this.key=key;
  }
  private record Work(UUID ranking,UUID revision,UUID round) {}
  private record Reserved(boolean ready,UUID claim) {}
  private record Pending(byte[] encrypted,long generation,int attempts,String message,
      String roleId,String botName,String mentionRoleId) {}
  record Round(String title,long number,boolean revealed,boolean removed,
      UUID ranking,UUID entry,String poster,String contributor,OffsetDateTime createdAt) {
    Round(String title,long number,boolean revealed,boolean removed) {
      this(title,number,revealed,removed,null,null,null,null,null);
    }
  }
  record Score(String name,int score,String comment) { @Override public String toString(){return "Score[redacted]";} }

  @Override public void dispatchBatch() {
    // No outbound operations until contextual cutover completes and key is available.
    if (!"ACTIVE".equals(jdbc.queryForObject("select current_legacy_board_phase()",String.class))) return;
    final CollectionIntegrationSecret secret;
    try { secret=new CollectionIntegrationSecret(key); }
    catch (IllegalStateException unavailable) { return; }
    var work=jdbc.query("""
        select ranking_id,revision,round_id from collection_integration_refresh
        where provider='DISCORD' and attempts<8 and creation_claim is null and due_at<=clock_timestamp()
        order by due_at,ranking_id,round_id limit 8
        """,(rs,n)->new Work(rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class)));
    for (var candidate:work) {
      if (Thread.currentThread().isInterrupted()) return;
      try {
        // Commit the creation reservation before the network call. A crash or unknown response
        // intentionally leaves it terminal for that revision, not silently eligible for another POST.
        Reserved reserved=tx.execute(status->reserve(candidate));
        if (reserved!=null&&reserved.ready()) tx.executeWithoutResult(status->dispatch(candidate,secret,reserved.claim()));
      }
      catch (RuntimeException failure) {
        // No provider exception, request URI, payload or credential is logged here.
      }
    }
  }

  private Reserved reserve(Work w) {
    if (!"ACTIVE".equals(jdbc.queryForObject("select lock_legacy_board_phase()",String.class)))
      return new Reserved(false,null);
    if (jdbc.query("select id from ranking where id=? for update",(rs,n)->rs.getObject(1,UUID.class),w.ranking()).isEmpty())
      return new Reserved(false,null);
    var found=jdbc.query("""
        select m.remote_message_id is not null from collection_integration_refresh q
        left join collection_integration_message m on m.ranking_id=q.ranking_id and m.provider=q.provider
          and m.revision=q.revision and m.round_id=q.round_id
        where q.ranking_id=? and q.provider='DISCORD' and q.revision=? and q.round_id=?
          and q.creation_claim is null and q.attempts<8 and q.due_at<=clock_timestamp() for update of q
        """,(rs,n)->rs.getBoolean(1),w.ranking(),w.revision(),w.round());
    if (found.isEmpty()) return new Reserved(false,null);
    if (found.getFirst()) return new Reserved(true,null);
    UUID claim=UUID.randomUUID();
    jdbc.update("""
        update collection_integration_refresh set creation_claim=?
        where ranking_id=? and provider='DISCORD' and revision=? and round_id=?
        """,claim,w.ranking(),w.revision(),w.round());
    return new Reserved(true,claim);
  }

  private void dispatch(Work w,CollectionIntegrationSecret secret,UUID claim) {
    if (!"ACTIVE".equals(jdbc.queryForObject("select lock_legacy_board_phase()",String.class))) return;
    // Match owner mutation lock order; a concurrent rotation cannot send through the retired revision afterward.
    var owner=jdbc.query("select archived_at is not null from ranking where id=? for update",
        (rs,n)->rs.getBoolean(1),w.ranking());
    if (owner.isEmpty()) return;
    var rows=jdbc.query("""
        select i.encrypted_secret,q.generation,q.attempts,m.remote_message_id,i.role_id,i.bot_name,q.mention_role_id
        from collection_integration_refresh q join collection_integration i
          on i.ranking_id=q.ranking_id and i.provider=q.provider and i.revision=q.revision
        left join collection_integration_message m on m.ranking_id=q.ranking_id and m.provider=q.provider
          and m.revision=q.revision and m.round_id=q.round_id
        where q.ranking_id=? and q.provider='DISCORD' and q.revision=? and q.round_id=?
          and q.attempts<8 and q.due_at<=clock_timestamp()
          and q.creation_claim is not distinct from cast(? as uuid) for update of q,i
        """,(rs,n)->new Pending(rs.getBytes(1),rs.getLong(2),rs.getInt(3),rs.getString(4),rs.getString(5),rs.getString(6),rs.getString(7)),
        w.ranking(),w.revision(),w.round(),claim);
    if (rows.isEmpty()) return;
    Pending pending=rows.getFirst();
    if (owner.getFirst()) { finish(w,pending);return; }
    var rounds=jdbc.query("""
        select coalesce(nullif(m.portuguese_title,''),nullif(m.english_title,''),'Movie'),r.round_number,
          coalesce(r.revealed,false),e.removed_at is not null,e.entry_id,m.url_image,
          coalesce(u.name,'Usuário excluído #' || a.deleted_public_code::text,'Usuário desconhecido'),
          e.created_at
        from ranking_movie_round r join ranking_movie_entry e on e.ranking_id=r.ranking_id and e.entry_id=r.entry_id
        join movie m on m.id=e.movie_id
        left join ranking_author_identity a on a.ranking_id=e.ranking_id and a.author_id=e.added_by_author_id
        left join "user" u on u.id=a.account_id
        where r.ranking_id=? and r.round_id=?
        """,(rs,n)->new Round(rs.getString(1),rs.getLong(2),rs.getBoolean(3),rs.getBoolean(4),
            w.ranking(),rs.getObject(5,UUID.class),rs.getString(6),rs.getString(7),rs.getObject(8,OffsetDateTime.class)),
        w.ranking(),w.round());
    if (rounds.isEmpty()) { finish(w,pending);return; }
    Round round=rounds.getFirst();
    if (round.removed() && pending.message()==null) { finish(w,pending);return; }
    // Never query concealed scores for external rendering. Every join carries scope identity.
    List<Score> scores=round.revealed()&&!round.removed()?jdbc.query("""
        select coalesce(u.name,'Deleted user #' || a.deleted_public_code::text),n.score,n.comment
        from ranking_movie_rating n join ranking_author_identity a
          on a.ranking_id=n.ranking_id and a.author_id=n.author_id
        left join "user" u on u.id=a.account_id
        where n.ranking_id=? and n.round_id=? and n.score is not null order by n.author_id
        """,(rs,n)->new Score(rs.getString(1),rs.getInt(2),rs.getString(3)),w.ranking(),w.round()):List.of();
    boolean create=pending.message()==null;
    // A historical, edited, manually retried or removed item can never ping a role.
    String mention=create&&!round.removed()&&Objects.equals(pending.roleId(),pending.mentionRoleId())
        ?pending.mentionRoleId():null;
    Map<String,Object> payload=payload(round,scores,create?pending.botName():null,mention);
    if(!create&&!round.removed())payload.remove("content");
    CollectionDiscordTransport.Delivery delivered;
    try { delivered=transport.deliver(secret.decryptDiscord(w.ranking(),w.revision(),pending.encrypted()),pending.message(),payload); }
    catch (RuntimeException failure) { delivered=new CollectionDiscordTransport.Delivery(CollectionDiscordTransport.Outcome.TERMINAL,null); }
    if (delivered.outcome()==CollectionDiscordTransport.Outcome.SUCCESS) {
      if (pending.message()==null) jdbc.update("""
          insert into collection_integration_message(ranking_id,provider,revision,round_id,remote_message_id)
          values (?,'DISCORD',?,?,?)
          """,w.ranking(),w.revision(),w.round(),delivered.messageId());
      finish(w,pending);
    } else {
      int attempts=delivered.outcome()==CollectionDiscordTransport.Outcome.TERMINAL?8:pending.attempts()+1;
      jdbc.update("""
          update collection_integration_refresh set attempts=?,due_at=clock_timestamp()+?*interval '1 second',
            creation_claim=cast(? as uuid)
          where ranking_id=? and provider='DISCORD' and revision=? and round_id=? and generation=?
          """,attempts,Math.min(1800,30*(1<<Math.min(attempts,6))),
          delivered.outcome()==CollectionDiscordTransport.Outcome.TERMINAL?claim:null,w.ranking(),w.revision(),w.round(),pending.generation());
    }
  }
  private void finish(Work w,Pending pending) {
    jdbc.update("""
        delete from collection_integration_refresh where ranking_id=? and provider='DISCORD'
          and revision=? and round_id=? and generation=?
        """,w.ranking(),w.revision(),w.round(),pending.generation());
  }
  static Map<String,Object> payload(Round round,List<Score> scores) {
    return payload(round,scores,null,null);
  }
  static Map<String,Object> payload(Round round,List<Score> scores,String botName,String roleId) {
    // Defense in depth: callers cannot accidentally pass concealed text to the renderer.
    if(!round.revealed()||round.removed())scores=List.of();
    String title=round.title()+(round.number()>1?" | Round "+round.number():"");
    if (round.removed()) title+=" | Removido / Removed";
    else if (round.revealed()&&!scores.isEmpty())
      title+=" | Nota: "+String.format(Locale.ROOT,"%.1f",scores.stream().mapToInt(Score::score).average().orElse(0));
    var limited=scores.stream().limit(25).toList();
    var fields=new ArrayList<Map<String,Object>>();
    Map<String,Object> embed=new LinkedHashMap<>();
    embed.put("title",truncate(title,240));
    embed.put("color",3447003);
    embed.put("fields",fields);
    String footer="";
    // Do not retain registration/picture/link metadata in a removal tombstone.
    if(!round.removed()) {
      if(round.ranking()!=null && round.entry()!=null)
        embed.put("url","https://www.moviemux.com/movies/collections/"+round.ranking()+"/films/"+round.entry());
      String image=posterUrl(round.poster());
      if(image!=null)embed.put("image",Map.of("url",image));
      if(round.contributor()!=null) {
        footer="Cadastrado por: "+truncate(round.contributor(),100);
        embed.put("footer",Map.of("text",footer));
      }
      if(round.createdAt()!=null)embed.put("timestamp",round.createdAt().toInstant().toString());
    }
    // Discord permits 25 fields and 6000 characters total. Reserve every score/name first,
    // then divide remaining space among comments, avoiding a first-review monopoly.
    int remaining=6000-truncate(title,240).length()-footer.length();
    int comments=0;
    for(var score:limited){
      remaining-=truncate(score.name(),100).length()+Integer.toString(score.score()).length();
      if(score.comment()!=null&&!score.comment().isBlank())comments++;
    }
    for(var score:limited){
      String value=Integer.toString(score.score());
      boolean hasComment=score.comment()!=null&&!score.comment().isBlank();
      if(hasComment){
        int allowance=Math.min(1024-value.length()-1,Math.max(0,remaining/Math.max(1,comments)-1));
        if(allowance>0){
          String comment=truncate(plainText(score.comment()),allowance);
          if(!comment.isBlank()){value+="\n"+comment;remaining-=1+comment.length();}
        }
        comments--;
      }
      fields.add(Map.of("name",truncate(score.name(),100),"value",value,"inline",!hasComment));
    }
    // Role IDs are strictly numeric and ONLY enter the controlled message-content field.
    // No arbitrary content or mentions from contributor names, movie metadata, or comments.
    boolean mention=!round.removed()&&CollectionDiscordPresentation.validRoleId(roleId);
    Map<String,Object> result=new LinkedHashMap<>();
    result.put("content",mention?"<@&"+roleId+">":"");
    result.put("allowed_mentions",mention?Map.of("parse",List.of(),"roles",List.of(roleId)):Map.of("parse",List.of()));
    result.put("embeds",List.of(embed));
    if(CollectionDiscordPresentation.validBotName(botName))result.put("username",botName);
    return result;
  }
  // Discord fetches the image, so only canonical TMDB CDN paths are eligible. Other
  // poster hosts or malformed URLs are omitted rather than relaying arbitrary URLs.
  private static final Pattern POSTER_PATH = Pattern.compile("/[A-Za-z0-9_-]+[.](?:jpg|jpeg|png|webp)");
  private static boolean isSafePosterPath(String path) {
    return path != null && path.length() <= 255 && POSTER_PATH.matcher(path).matches();
  }
  private static String posterUrl(String image) {
    if(isSafePosterPath(image))return "https://image.tmdb.org/t/p/original"+image;
    if(image==null||image.length()>300)return null;
    String prefix="https://image.tmdb.org/t/p/";
    if(!image.startsWith(prefix))return null;
    String path=image.substring(prefix.length());
    int slash=path.indexOf('/');
    if(slash<0||!path.substring(0,slash).matches("original|w[0-9]{2,4}"))return null;
    return isSafePosterPath(path.substring(slash))?image:null;
  }
  private static String plainText(String text) {
    // Escape Discord markdown delimiters; explicit allowed_mentions below suppresses mentions.
    return text.replace("\\","\\\\").replace("*","\\*").replace("_","\\_")
        .replace("~","\\~").replace("`","\\`").replace("|","\\|").replace(">","\\>")
        .replace("[","\\[").replace("]","\\]").replace("(","\\(").replace(")","\\)").replace("#","\\#");
  }
  private static String truncate(String value,int limit) {
    if(limit<=0)return "";
    if (value==null||value.isBlank()) return "Movie";
    if(value.length()<=limit)return value;
    int end=limit;
    if(Character.isHighSurrogate(value.charAt(end-1)))end--;
    while(end>0&&value.charAt(end-1)=='\\')end--;
    return value.substring(0,end);
  }
}
