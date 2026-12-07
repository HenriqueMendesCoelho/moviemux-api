package com.moviemux.rankingcontent.domain.model;
import com.moviemux.progression.domain.model.DisplayProgressionBadge;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class CollectionLibraryView {
  private CollectionLibraryView() {}
  public enum Order {
    TITLE_ASC, TITLE_DESC, RELEASE_ASC, RELEASE_DESC, RATING_ASC, RATING_DESC,
    ADDED_ASC, ADDED_DESC, RUNTIME_ASC, RUNTIME_DESC
  }
  public record Query(String title, List<Long> genres, Order order, int page, int size, boolean portuguese) {
    public Query { genres=List.copyOf(genres); }
  }
  public record Genre(long id, String name, Long tmdbId) {}
  public record Card(UUID entryId, UUID movieId, Long tmdbId, String originalTitle, String englishTitle,
      String portugueseTitle, String urlImage, LocalDate releaseDate, Integer runtime,
      OffsetDateTime createdAt, String ratingTotal, String ratingVotes, boolean partial, long roundCount) {}
  public record Page(List<Card> items, long total, List<Genre> genres) {
    public Page { items=List.copyOf(items); genres=List.copyOf(genres); }
  }
  public record RoundPreview(UUID roundId,long number,String description,OffsetDateTime createdAt,OffsetDateTime updatedAt,Boolean revealed,boolean canReveal) {
    public RoundPreview(UUID roundId,long number,String description,OffsetDateTime createdAt,OffsetDateTime updatedAt,Boolean revealed){this(roundId,number,description,createdAt,updatedAt,revealed,false);}
  }
  public record RoundPage(List<RoundPreview> items,Long nextCursor) { public RoundPage {items=List.copyOf(items);} }
  public record Detail(Card film, String description, String director, String imdbId,
      String portugueseUrlTrailer, String englishUrlTrailer, List<Genre> genres, boolean repeatRoundsEnabled, RoundPreview latestRound,
      String addedByDisplayName, UUID addedByPublicCode, boolean addedByDeleted, String entryDescription, boolean canEditEntryDescription, DisplayProgressionBadge addedByProgressionBadge,String addedByAvatarUrl, String descriptionEn) {
    public Detail(Card film,String description,String director,String imdbId,String portugueseUrlTrailer,String englishUrlTrailer,List<Genre> genres,boolean repeatRoundsEnabled,RoundPreview latestRound,String addedByDisplayName,UUID addedByPublicCode,boolean addedByDeleted,String entryDescription,boolean canEditEntryDescription,DisplayProgressionBadge addedByProgressionBadge,String addedByAvatarUrl){this(film,description,director,imdbId,portugueseUrlTrailer,englishUrlTrailer,genres,repeatRoundsEnabled,latestRound,addedByDisplayName,addedByPublicCode,addedByDeleted,entryDescription,canEditEntryDescription,addedByProgressionBadge,addedByAvatarUrl,null);}
    public Detail(Card film,String description,String director,String imdbId,String portugueseUrlTrailer,String englishUrlTrailer,List<Genre> genres,boolean repeatRoundsEnabled,RoundPreview latestRound,String addedByDisplayName,UUID addedByPublicCode,boolean addedByDeleted,String entryDescription,boolean canEditEntryDescription,DisplayProgressionBadge addedByProgressionBadge){this(film,description,director,imdbId,portugueseUrlTrailer,englishUrlTrailer,genres,repeatRoundsEnabled,latestRound,addedByDisplayName,addedByPublicCode,addedByDeleted,entryDescription,canEditEntryDescription,addedByProgressionBadge,null);}
    public Detail(Card film,String description,String director,String imdbId,String portugueseUrlTrailer,String englishUrlTrailer,List<Genre> genres,boolean repeatRoundsEnabled,RoundPreview latestRound,String addedByDisplayName,UUID addedByPublicCode,boolean addedByDeleted,String entryDescription,boolean canEditEntryDescription){this(film,description,director,imdbId,portugueseUrlTrailer,englishUrlTrailer,genres,repeatRoundsEnabled,latestRound,addedByDisplayName,addedByPublicCode,addedByDeleted,entryDescription,canEditEntryDescription,null);}
    public Detail(Card film,String description,String director,String imdbId,String portugueseUrlTrailer,String englishUrlTrailer,List<Genre> genres,boolean repeatRoundsEnabled,RoundPreview latestRound,String addedByDisplayName,UUID addedByPublicCode,boolean addedByDeleted){
      this(film,description,director,imdbId,portugueseUrlTrailer,englishUrlTrailer,genres,repeatRoundsEnabled,latestRound,addedByDisplayName,addedByPublicCode,addedByDeleted,null,false,null);
    }
    public Detail { genres=List.copyOf(genres); }
  }
}
