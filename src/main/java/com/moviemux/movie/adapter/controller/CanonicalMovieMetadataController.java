package com.moviemux.movie.adapter.controller;

import com.moviemux.movie.domain.exception.InvalidManualCatalogMovieException;
import com.moviemux.movie.domain.exception.ManualCatalogForbiddenException;
import com.moviemux.movie.domain.exception.CanonicalMovieNotFoundException;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.View;
import com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin;
import com.moviemux.movie.domain.usecase.ManageCanonicalMovieMetadata;
import java.util.Map;
import java.util.List;
import java.time.LocalDate;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
@PreAuthorize("hasRole('ADM')")
@RequestMapping("/restricted/movies/catalog/{movieId}")
public class CanonicalMovieMetadataController {
  private final ManageCanonicalMovieMetadata metadata;

  public CanonicalMovieMetadataController(ManageCanonicalMovieMetadata metadata) {this.metadata=metadata;}

  @GetMapping
  public ResponseEntity<MetadataResponse> find(@PathVariable UUID movieId,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MetadataResponse.from(metadata.find(actor(id,principal),movieId)));
  }

  @PutMapping
  public ResponseEntity<MetadataResponse> update(@PathVariable UUID movieId,@RequestBody Edit edit,
      @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(MetadataResponse.from(metadata.update(actor(id,principal),movieId,edit)));
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record MetadataResponse(UUID id,String portugueseTitle,String englishTitle,String originalTitle,String director,
      String urlImage,String portugueseUrlTrailer,String englishUrlTrailer,String description,LocalDate releaseDate,
      Long tmdbId,String imdbId,Integer runtime,List<GenreResponse> genres,String descriptionPtBr,String descriptionEn){
    static MetadataResponse from(View x){
      return new MetadataResponse(x.id(),x.portugueseTitle(),x.englishTitle(),x.originalTitle(),x.director(),
          x.urlImage(),x.portugueseUrlTrailer(),x.englishUrlTrailer(),x.description(),x.releaseDate(),
          x.tmdbId(),x.imdbId(),x.runtime(),x.genres().stream().map(g->new GenreResponse(g.id(),g.name(),g.tmdbId())).toList(),x.description(),x.descriptionEn());
    }
  }
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record GenreResponse(long id,String name,Long tmdbId){}
  private Admin actor(UUID id,UserDetails principal) {
    if(id==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()||
        !principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())throw new ManualCatalogForbiddenException();
    return new Admin(id,true);
  }

  @ExceptionHandler(ManualCatalogForbiddenException.class)
  ResponseEntity<Map<String,String>> forbidden(){return error(HttpStatus.FORBIDDEN,"catalog.manual_forbidden");}
  @ExceptionHandler(CanonicalMovieNotFoundException.class)
  ResponseEntity<Map<String,String>> notFound(){return error(HttpStatus.NOT_FOUND,"catalog.not_found");}
  @ExceptionHandler({InvalidManualCatalogMovieException.class,HttpMessageNotReadableException.class,MethodArgumentTypeMismatchException.class})
  ResponseEntity<Map<String,String>> invalid(){return error(HttpStatus.BAD_REQUEST,"catalog.invalid_metadata");}
  @ExceptionHandler(DataIntegrityViolationException.class)
  ResponseEntity<Map<String,String>> conflict(){return error(HttpStatus.CONFLICT,"catalog.metadata_conflict");}
  @ExceptionHandler(DataAccessException.class)
  ResponseEntity<Map<String,String>> failed(){return error(HttpStatus.INTERNAL_SERVER_ERROR,"catalog.operation_failed");}
  private ResponseEntity<Map<String,String>> error(HttpStatus status,String code){
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code",code));
  }
}
