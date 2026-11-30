package com.moviemux.series.adapter.repository.rest;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.moviemux.series.domain.exception.TvCatalogNotFoundException;
import com.moviemux.series.domain.exception.TvCatalogUnavailableException;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.repository.TvCatalogProvider;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Repository;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Repository
public class KitTvCatalogProvider implements TvCatalogProvider {
  private static final Pattern MEDIA_PATH=Pattern.compile("/[A-Za-z0-9_-]{1,220}\\.(?i:jpg|jpeg|png|webp)");
  private static final int MAX_RESPONSE_BYTES=2*1024*1024;
  private static final ObjectReader JSON=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  private final RestClient kit;
  public KitTvCatalogProvider(@Qualifier("restClientKitSummary") RestClient kit){this.kit=kit;}

  @Override public TvCatalog.SearchPage search(String query,int page,String language) {
    try {
      var body=read(kit.get().uri(b->b.path("/api/v1/tmdb/search/tv").queryParam("query","{query}")
        .queryParam("page","{page}").queryParam("language","{language}").queryParam("include_adult","false")
        .build(Map.of("query",query,"page",page,"language",language))));
      object(body);
      int returned=integer(body,"page",1,Integer.MAX_VALUE),pages=integer(body,"total_pages",0,Integer.MAX_VALUE);
      if(returned!=page || (pages>0&&returned>pages)) throw invalid();
      var results=array(body,"results",20);
      var items=new ArrayList<TvCatalog.Series>();var ids=new HashSet<Long>();
      for(var row:results){
        var item=summary(row);
        if(!ids.add(item.tmdbId())) throw invalid();
        if(!row.path("adult").asBoolean(false)) items.add(item);
      }
      return new TvCatalog.SearchPage(returned,Math.min(500,pages),items);
    } catch(RestClientResponseException ex) { throw remote(ex); }
      catch(TvCatalogUnavailableException | TvCatalogNotFoundException ex){throw ex;}
      catch(Exception ex){throw invalid();}
  }

  @Override public TvCatalog.SeriesDetails series(long tmdbId,String language) {
    try {
      var body=read(kit.get().uri(b->b.path("/api/v1/tmdb/tv/{series}").queryParam("language","{language}")
        .build(Map.of("series",tmdbId,"language",language))));
      var series=summary(body);
      if(series.tmdbId()!=tmdbId) throw invalid();
      var seasons=new ArrayList<TvCatalog.Season>();var ids=new HashSet<Long>();var numbers=new HashSet<Integer>();
      for(var row:array(body,"seasons",200)){
        object(row);
        long id=identity(row);int number=integer(row,"season_number",0,Integer.MAX_VALUE);
        if(!ids.add(id)||!numbers.add(number)) throw invalid();
        seasons.add(new TvCatalog.Season(id,number,optionalInteger(row,"episode_count",0,Integer.MAX_VALUE)));
      }
      seasons.sort(java.util.Comparator.comparingInt(TvCatalog.Season::seasonNumber));
      return new TvCatalog.SeriesDetails(series,seasons);
    } catch(RestClientResponseException ex){throw remote(ex);}
      catch(TvCatalogUnavailableException | TvCatalogNotFoundException ex){throw ex;}
      catch(Exception ex){throw invalid();}
  }

  @Override public TvCatalog.SeasonDetails season(long tmdbId,int seasonNumber,String language) {
    try {
      var body=read(kit.get().uri(b->b.path("/api/v1/tmdb/tv/{series}/season/{season}").queryParam("language","{language}")
          .build(Map.of("series",tmdbId,"season",seasonNumber,"language",language))));
      object(body);
      long id=identity(body);int number=integer(body,"season_number",0,Integer.MAX_VALUE);
      if(number!=seasonNumber)throw invalid();
      var episodes=new ArrayList<TvCatalog.Episode>();var ids=new HashSet<Long>();var numbers=new HashSet<Integer>();
      for(var row:array(body,"episodes",500)){
        object(row);
        long episodeId=identity(row);int episodeNumber=integer(row,"episode_number",0,Integer.MAX_VALUE);
        if((!row.path("season_number").isMissingNode()&&!row.path("season_number").isNull()&&integer(row,"season_number",0,Integer.MAX_VALUE)!=number)
            || (!row.path("show_id").isMissingNode()&&!row.path("show_id").isNull()&&positive(row.get("show_id"))!=tmdbId)
            || !ids.add(episodeId)||!numbers.add(episodeNumber)) throw invalid();
        episodes.add(new TvCatalog.Episode(episodeId,episodeNumber,date(row,"air_date"),optionalInteger(row,"runtime",1,Integer.MAX_VALUE)));
      }
      episodes.sort(java.util.Comparator.comparingInt(TvCatalog.Episode::episodeNumber));
      return new TvCatalog.SeasonDetails(id,number,episodes);
    } catch(RestClientResponseException ex){throw remote(ex);}
      catch(TvCatalogUnavailableException | TvCatalogNotFoundException ex){throw ex;}
      catch(Exception ex){throw invalid();}
  }

  private JsonNode read(RestClient.RequestHeadersSpec<?> request) {
    return request.exchange((req,res)->{
      int status=res.getStatusCode().value();
      if(status==404)throw new TvCatalogNotFoundException();
      if(status<200||status>=300)throw invalid();
      byte[] bytes=res.getBody().readNBytes(MAX_RESPONSE_BYTES+1);
      if(bytes.length==0||bytes.length>MAX_RESPONSE_BYTES)throw invalid();
      return JSON.readValue(bytes);
    });
  }

  private TvCatalog.Series summary(JsonNode row){
    object(row);
    return new TvCatalog.Series(identity(row),text(row,"name",200,true),text(row,"original_name",200,false),
        path(row,"poster_path"),path(row,"backdrop_path"),date(row,"first_air_date"));
  }
  private static void object(JsonNode row){if(row==null||!row.isObject())throw invalid();}
  private static JsonNode array(JsonNode row,String name,int max){var a=row.path(name);if(!a.isArray()||a.size()>max)throw invalid();return a;}
  private static long identity(JsonNode row){return positive(row.path("id"));}
  private static long positive(JsonNode value){if(value==null||!value.isIntegralNumber()||!value.canConvertToLong()||value.longValue()<=0)throw invalid();return value.longValue();}
  private static int integer(JsonNode row,String name,int min,int max){var n=row.path(name);if(!n.isIntegralNumber()||!n.canConvertToInt()||n.intValue()<min||n.intValue()>max)throw invalid();return n.intValue();}
  private static Integer optionalInteger(JsonNode row,String name,int min,int max){var n=row.path(name);return n.isMissingNode()||n.isNull()?null:integer(row,name,min,max);}
  private static String text(JsonNode row,String name,int max,boolean required){
    var n=row.path(name);
    if(n.isMissingNode()||n.isNull()) {if(required)throw invalid();return null;}
    if(!n.isTextual())throw invalid();
    String s=n.textValue().strip();
    if(s.isEmpty()) {if(required)throw invalid();return null;}
    if(s.codePointCount(0,s.length())>max||s.codePoints().anyMatch(cp->Character.isISOControl(cp)||(cp>=Character.MIN_SURROGATE&&cp<=Character.MAX_SURROGATE)))throw invalid();
    return s;
  }
  private static String path(JsonNode row,String key){String value=text(row,key,255,false);if(value!=null&&!MEDIA_PATH.matcher(value).matches())throw invalid();return value;}
  private static LocalDate date(JsonNode row,String key){String value=text(row,key,10,false);if(value==null)return null;try{return LocalDate.parse(value);}catch(DateTimeParseException ex){throw invalid();}}
  private static TvCatalogUnavailableException invalid(){return new TvCatalogUnavailableException();}
  private static RuntimeException remote(RestClientResponseException ex){return ex.getStatusCode().value()==404?new TvCatalogNotFoundException():invalid();}
}
