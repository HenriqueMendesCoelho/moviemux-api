package com.moviemux.rankingcontent.adapter.controller.dto;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.rankingcontent.domain.model.CollectionRoundReviews;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
public final class CollectionRoundReviewsHttpDto {
 private CollectionRoundReviewsHttpDto(){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Review(UUID publicCode,String displayName,boolean deleted,boolean own,Integer score,OffsetDateTime createdAt,OffsetDateTime updatedAt,DisplayProgressionBadge progressionBadge,String avatarUrl,@JsonInclude(JsonInclude.Include.NON_NULL) String comment){ @Override public String toString(){return "ReviewProjection[redacted]";} }
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Page(UUID roundId,Boolean revealed,List<Review> items,long total){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Own(UUID roundId,boolean present,Integer score,OffsetDateTime recoverableUntil,@JsonInclude(JsonInclude.Include.NON_NULL) String comment){ @Override public String toString(){return "ReviewProjection[redacted]";} }
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Participant(UUID publicCode,String displayName,boolean deleted,boolean own){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Participation(UUID roundId,Boolean revealed,List<Participant> items,long total){}
 public static Participation participation(CollectionRoundReviews.Participation x){return new Participation(x.roundId(),x.revealed(),x.items().stream().map(p->new Participant(p.publicCode(),p.displayName(),p.deleted(),p.own())).toList(),x.total());}
 public static Page page(CollectionRoundReviews x){return new Page(x.roundId(),x.revealed(),x.items().stream().map(r->new Review(r.publicCode(),r.displayName(),r.deleted(),r.own(),r.score(),r.createdAt(),r.updatedAt(),r.progressionBadge(),r.avatarUrl(),r.comment())).toList(),x.total());}
 public static Own own(CollectionRoundReviews.OwnStatus x){return new Own(x.roundId(),x.present(),x.score(),x.recoverableUntil(),x.comment());}
}
