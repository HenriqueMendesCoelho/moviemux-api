package com.moviemux.series.adapter.controller;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.series.domain.repository.TvScopeRatings;
import com.moviemux.series.domain.repository.TvScopeRatings.Target;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import static com.moviemux.series.adapter.controller.TvCollectionHttp.*;

@ConditionalOnProperty(name="tv.enabled",havingValue="true")
@RestController
@RequestMapping("/tv/collections/{collection}/entries/{entry}")
public class TvScopeRatingController {
  private final TvScopeRatings ratings;
  public TvScopeRatingController(TvScopeRatings ratings){this.ratings=ratings;}
  private Target target(String collection,String entry,String season,UUID user,UserDetails principal){
    return new Target(id(collection),id(entry),season==null?null:id(season),actor(user,principal));
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  record SeriesDetail(UUID entryId,Integer ownScore,boolean revealed,boolean canReveal,Long reviewCount,Long totalScore,BigDecimal averageRating,String ownComment){ @Override public String toString(){return "RatingDetail[redacted]";} }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  record SeasonDetail(UUID seasonId,int seasonNumber,Integer ownScore,boolean revealed,boolean canReveal,Long reviewCount,Long totalScore,BigDecimal averageRating,String ownComment){ @Override public String toString(){return "RatingDetail[redacted]";} }
  record SeriesRating(UUID entryId,int score){}
  record SeasonRating(UUID seasonId,int score){}
  record SeriesDisclosure(UUID entryId,boolean revealed){}
  record SeasonDisclosure(UUID seasonId,boolean revealed){}

  @GetMapping("/rating")
  ResponseEntity<SeriesDetail> series(@PathVariable String collection,@PathVariable String entry,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);var t=target(collection,entry,null,user,principal);var d=ratings.detail(t);
    return ok(new SeriesDetail(t.entry(),d.ownScore(),d.revealed(),d.canReveal(),d.reviewCount(),d.totalScore(),d.averageRating(),d.ownComment()));
  }
  @GetMapping("/seasons/{season}")
  ResponseEntity<SeasonDetail> season(@PathVariable String collection,@PathVariable String entry,@PathVariable String season,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);var t=target(collection,entry,season,user,principal);var d=ratings.detail(t);
    return ok(new SeasonDetail(t.season(),d.seasonNumber(),d.ownScore(),d.revealed(),d.canReveal(),d.reviewCount(),d.totalScore(),d.averageRating(),d.ownComment()));
  }
  @GetMapping({"/reviews","/seasons/{season}/reviews"})
  ResponseEntity<ReviewPhotos> reviews(@PathVariable String collection,@PathVariable String entry,@PathVariable(required=false) String season,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);return ok(ReviewPhotos.from(ratings.reviews(target(collection,entry,season,user,principal))));
  }
  @PutMapping("/rating/me")
  ResponseEntity<SeriesRating> rateSeries(@PathVariable String collection,@PathVariable String entry,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var r=ratingBody(request);var t=target(collection,entry,null,user,principal);
    if(r.comment().supplied())ratings.rate(t,r.score(),r.comment());else ratings.rate(t,r.score());return ok(new SeriesRating(t.entry(),r.score()));
  }
  @PutMapping("/seasons/{season}/rating/me")
  ResponseEntity<SeasonRating> rateSeason(@PathVariable String collection,@PathVariable String entry,@PathVariable String season,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    var r=ratingBody(request);var t=target(collection,entry,season,user,principal);
    if(r.comment().supplied())ratings.rate(t,r.score(),r.comment());else ratings.rate(t,r.score());return ok(new SeasonRating(t.season(),r.score()));
  }
  @PostMapping("/reveal")
  ResponseEntity<SeriesDisclosure> revealSeries(@PathVariable String collection,@PathVariable String entry,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);var t=target(collection,entry,null,user,principal);ratings.reveal(t);return ok(new SeriesDisclosure(t.entry(),true));
  }
  @PostMapping("/seasons/{season}/reveal")
  ResponseEntity<SeasonDisclosure> revealSeason(@PathVariable String collection,@PathVariable String entry,@PathVariable String season,HttpServletRequest request,
      @AuthenticationPrincipal(expression="userid") UUID user,@AuthenticationPrincipal UserDetails principal){
    empty(request);var t=target(collection,entry,season,user,principal);ratings.reveal(t);return ok(new SeasonDisclosure(t.season(),true));
  }
}
