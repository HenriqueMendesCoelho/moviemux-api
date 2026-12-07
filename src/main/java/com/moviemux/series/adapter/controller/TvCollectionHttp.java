package com.moviemux.series.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.moviemux.series.domain.model.TvCollections;
import com.moviemux.rankingcontent.domain.model.RatingComment;
import com.moviemux.rankingcontent.domain.exception.InvalidOwnRoundRatingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.moviemux.series.domain.exception.TvCollectionDeniedException;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.userdetails.UserDetails;

final class TvCollectionHttp {
  private TvCollectionHttp(){}
  private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
  private static final ObjectReader JSON=new ObjectMapper().readerFor(JsonNode.class)
      .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
  static final class Invalid extends RuntimeException {}
  static UUID actor(UUID id,UserDetails p){
    if(id==null||p==null||!p.isEnabled()||!p.isAccountNonLocked()||!p.isAccountNonExpired()||!p.isCredentialsNonExpired())
      throw new TvCollectionDeniedException();
    return id;
  }
  static UUID id(String text){
    if(text==null||!UUID_PATTERN.matcher(text).matches())throw new TvCollectionDeniedException();
    return UUID.fromString(text);
  }
  static void empty(HttpServletRequest request){readEmpty(request,Set.of());}
  static void readEmpty(HttpServletRequest request,Set<String> allowed){
    if(request.getContentLengthLong()>0||(request.getQueryString()!=null&&request.getQueryString().length()>1024))throw new Invalid();
    try{if(request.getInputStream().read()!=-1)throw new Invalid();}catch(IOException e){throw new Invalid();}
    if(request.getParameterMap().entrySet().stream().anyMatch(e->!allowed.contains(e.getKey())||e.getValue().length!=1))throw new Invalid();
    if(allowed.isEmpty()&&request.getQueryString()!=null)throw new Invalid();
  }
  static JsonNode body(HttpServletRequest request,Set<String> fields){
    return body(request,fields,Set.of(),2048);
  }
  private static JsonNode body(HttpServletRequest request,Set<String> required,Set<String> optional,int limit){
    if(request.getQueryString()!=null||request.getContentLengthLong()>limit)throw new Invalid();
    try{
      byte[] bytes=request.getInputStream().readNBytes(limit+1);
      if(bytes.length==0||bytes.length>limit)throw new Invalid();
      JsonNode value=JSON.readValue(bytes);
      if(value==null||!value.isObject()||!required.stream().allMatch(value::has))throw new Invalid();
      var fields=value.fieldNames();
      while(fields.hasNext()){
        String field=fields.next();
        if(!required.contains(field)&&!optional.contains(field))throw new Invalid();
      }
      return value;
    }catch(IOException e){throw new Invalid();}
  }
  record RatingRequest(int score,RatingComment comment){}
  static RatingRequest ratingBody(HttpServletRequest request){
    var value=body(request,Set.of("score"),Set.of("comment"),4096);
    var raw=value.get("comment");
    if(raw!=null&&!raw.isNull()&&!raw.isTextual())throw new Invalid();
    try {
      return new RatingRequest(score(value.get("score")),raw==null?RatingComment.omitted():
        RatingComment.supplied(raw.isNull()?null:raw.textValue()));
    } catch(InvalidOwnRoundRatingException e){throw new Invalid();}
  }
  static String text(JsonNode value){if(value==null||!value.isTextual())throw new Invalid();return value.textValue();}
  static long providerId(JsonNode value){if(value==null||!value.isIntegralNumber()||!value.canConvertToLong()||value.longValue()<=0)throw new Invalid();return value.longValue();}
  static int score(JsonNode value){if(value==null||!value.isIntegralNumber()||!value.canConvertToInt()||value.intValue()<0||value.intValue()>10)throw new Invalid();return value.intValue();}
  static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);}
  static ResponseEntity<Void> empty(int status){return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).build();}
  record MemberPhoto(UUID membershipId,String displayName,boolean owned,Set<TvCollections.Capability> capabilities,
      DisplayProgressionBadge progressionBadge,@JsonInclude(JsonInclude.Include.ALWAYS) String avatarUrl) {
    static MemberPhoto from(TvCollections.Member member) {
      return new MemberPhoto(member.membershipId(),member.displayName(),member.owned(),member.capabilities(),member.progressionBadge(),member.avatarUrl());
    }
  }
  record ReviewPhoto(String displayName,int score,DisplayProgressionBadge progressionBadge,
      @JsonInclude(JsonInclude.Include.ALWAYS) String avatarUrl,
      @JsonInclude(JsonInclude.Include.NON_NULL) String comment) {
    @Override public String toString(){return "ReviewPhoto[redacted]";}
    static ReviewPhoto from(TvCollections.Review review){
      return new ReviewPhoto(review.displayName(),review.score(),review.progressionBadge(),review.avatarUrl(),review.comment());
    }
  }
  record ReviewPhotos(boolean revealed,List<ReviewPhoto> reviews) {
    static ReviewPhotos from(TvCollections.Reviews reviews) {
      return new ReviewPhotos(reviews.revealed(),reviews.reviews().stream().map(ReviewPhoto::from).toList());
    }
  }
  record Paging(UUID after,int limit){}
  static Paging paging(HttpServletRequest request){
    readEmpty(request,Set.of("after","limit"));
    var rawAfter=request.getParameter("after");
    UUID after=null;
    if(rawAfter!=null){if(!UUID_PATTERN.matcher(rawAfter).matches())throw new Invalid();after=UUID.fromString(rawAfter);}
    var rawLimit=request.getParameter("limit");
    int limit=20;
    if(rawLimit!=null){
      if(!rawLimit.matches("[1-9][0-9]?"))throw new Invalid();
      limit=Integer.parseInt(rawLimit);if(limit>50)throw new Invalid();
    }
    return new Paging(after,limit);
  }
}
