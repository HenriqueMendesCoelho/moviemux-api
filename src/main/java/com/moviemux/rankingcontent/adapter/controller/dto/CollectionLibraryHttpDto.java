package com.moviemux.rankingcontent.adapter.controller.dto;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.rankingcontent.domain.model.CollectionLibraryView;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class CollectionLibraryHttpDto {
 private CollectionLibraryHttpDto(){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Genre(long id,String name,Long tmdbId){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Card(UUID entryId,UUID movieId,Long tmdbId,String originalTitle,String englishTitle,String portugueseTitle,
     String urlImage,LocalDate releaseDate,Integer runtime,OffsetDateTime createdAt,String ratingTotal,String ratingVotes,boolean partial,long roundCount){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Round(UUID roundId,long number,String description,OffsetDateTime createdAt,OffsetDateTime updatedAt,Boolean revealed,boolean canReveal){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Page(List<Card> items,long total,List<Genre> genres){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record Detail(Card film,String description,String director,String imdbId,String portugueseUrlTrailer,
     String englishUrlTrailer,List<Genre> genres,boolean repeatRoundsEnabled,Round latestRound,
     String addedByDisplayName,UUID addedByPublicCode,boolean addedByDeleted,String entryDescription,boolean canEditEntryDescription,DisplayProgressionBadge addedByProgressionBadge,String addedByAvatarUrl,String descriptionPtBr,String descriptionEn){}
 @JsonInclude(JsonInclude.Include.ALWAYS)
 public record RoundPage(List<Round> items,Long nextCursor){}
 public static Page page(CollectionLibraryView.Page x){return new Page(x.items().stream().map(CollectionLibraryHttpDto::card).toList(),x.total(),x.genres().stream().map(CollectionLibraryHttpDto::genre).toList());}
 public static Detail detail(CollectionLibraryView.Detail x){return new Detail(card(x.film()),x.description(),x.director(),x.imdbId(),
     x.portugueseUrlTrailer(),x.englishUrlTrailer(),x.genres().stream().map(CollectionLibraryHttpDto::genre).toList(),x.repeatRoundsEnabled(),x.latestRound()==null?null:round(x.latestRound()), x.addedByDisplayName(),x.addedByPublicCode(),x.addedByDeleted(),x.entryDescription(),x.canEditEntryDescription(),x.addedByProgressionBadge(),x.addedByAvatarUrl(),x.description(),x.descriptionEn());}
 public static RoundPage rounds(CollectionLibraryView.RoundPage x){return new RoundPage(x.items().stream().map(CollectionLibraryHttpDto::round).toList(),x.nextCursor());}
 private static Card card(CollectionLibraryView.Card x){return new Card(x.entryId(),x.movieId(),x.tmdbId(),x.originalTitle(),x.englishTitle(),x.portugueseTitle(),x.urlImage(),x.releaseDate(),x.runtime(),x.createdAt(),x.ratingTotal(),x.ratingVotes(),x.partial(),x.roundCount());}
 private static Genre genre(CollectionLibraryView.Genre x){return new Genre(x.id(),x.name(),x.tmdbId());}
 private static Round round(CollectionLibraryView.RoundPreview x){return new Round(x.roundId(),x.number(),x.description(),x.createdAt(),x.updatedAt(),x.revealed(),x.canReveal());}
}
