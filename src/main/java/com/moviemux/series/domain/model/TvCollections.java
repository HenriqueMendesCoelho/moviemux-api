package com.moviemux.series.domain.model;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Safe typed projections; no movie context, email, account UUID or hidden peer activity. */
public final class TvCollections {
  private TvCollections(){}
  public enum Admission { OPEN,INVITATION }
  public enum Capability { READ,RATE_OWN,ADD_ENTRY,INVITE_MEMBER,REVEAL_OWN_ENTRY,REVEAL_ENTRY }
  public enum State { MEMBER,NONE }
  public record Summary(UUID collectionId,String name,String visibility,Admission admission,boolean owned,Set<Capability> capabilities,long memberCount){}
  public record Page<T>(List<T> items,UUID nextCursor){public Page{items=List.copyOf(items);}}
  public record AdmissionState(Admission admission,State state){}
  public record Member(UUID membershipId,String displayName,boolean owned,Set<Capability> capabilities,DisplayProgressionBadge progressionBadge,String avatarUrl){
    public Member(UUID membershipId,String displayName,boolean owned,Set<Capability> capabilities,DisplayProgressionBadge progressionBadge){this(membershipId,displayName,owned,capabilities,progressionBadge,null);}
    public Member(UUID membershipId,String displayName,boolean owned,Set<Capability> capabilities){this(membershipId,displayName,owned,capabilities,null);}
  }
  public record Invitation(UUID invitationId,UUID collectionId,String collectionName,OffsetDateTime expiresAt){}
  public record Entry(UUID entryId,UUID seriesId,long tmdbId,String name,String originalName,String posterPath,String backdropPath,LocalDate firstAirDate){}
  public record Season(UUID seasonId,long tmdbId,int seasonNumber,Integer episodeCount,boolean synced){}
  public record Episode(UUID episodeId,int episodeNumber,LocalDate airDate,Integer runtime,boolean revealed,Integer ownScore){}
  public record EpisodeDetail(UUID episodeId,int episodeNumber,LocalDate airDate,Integer runtime,boolean revealed,Integer ownScore,
      boolean canReveal,Long reviewCount,Long totalScore,BigDecimal averageRating,String ownComment){
    public EpisodeDetail(UUID episodeId,int episodeNumber,LocalDate airDate,Integer runtime,boolean revealed,Integer ownScore,
      boolean canReveal,Long reviewCount,Long totalScore,BigDecimal averageRating){
      this(episodeId,episodeNumber,airDate,runtime,revealed,ownScore,canReveal,reviewCount,totalScore,averageRating,null);
    }
    @Override public String toString(){return "EpisodeDetail[redacted]";}
  }
  public record Review(String displayName,int score,DisplayProgressionBadge progressionBadge,String avatarUrl,String comment){
    public Review(String displayName,int score,DisplayProgressionBadge progressionBadge,String avatarUrl){this(displayName,score,progressionBadge,avatarUrl,null);}
    public Review(String displayName,int score,DisplayProgressionBadge progressionBadge){this(displayName,score,progressionBadge,null);}
    public Review(String displayName,int score){this(displayName,score,null);}
    @Override public String toString(){return "Review[redacted]";}
  }
  public record Reviews(boolean revealed,List<Review> reviews){public Reviews{reviews=List.copyOf(reviews);}}
  public record Rating(UUID episodeId,int score){}
  public record Disclosure(UUID episodeId,boolean revealed){}
  public record SeasonSource(UUID seriesId,long tmdbSeriesId,long tmdbSeasonId,int seasonNumber){}
}
