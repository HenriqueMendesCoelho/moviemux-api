package com.moviemux.movie.domain.usecase.impl;

import com.moviemux.movie.domain.exception.InvalidManualCatalogMovieException;
import com.moviemux.movie.domain.exception.ManualCatalogForbiddenException;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.View;
import com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin;
import com.moviemux.movie.domain.repository.CanonicalMovieMetadataRepository;
import com.moviemux.movie.domain.usecase.ManageCanonicalMovieMetadata;
import java.net.URI;
import java.util.HashSet;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation=Isolation.READ_COMMITTED)
public class ManageCanonicalMovieMetadataImpl implements ManageCanonicalMovieMetadata {
  private final CanonicalMovieMetadataRepository metadata;

  public ManageCanonicalMovieMetadataImpl(CanonicalMovieMetadataRepository metadata) {
    this.metadata=metadata;
  }

  @Override
  @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
  public View find(Admin actor,UUID movie) {
    validateActor(actor);
    return metadata.find(actor.userId(),movie);
  }

  @Override
  public View update(Admin actor,UUID movie,Edit edit) {
    validateActor(actor);
    if(edit==null || edit.genres()==null || edit.genres().size()>30)
      throw new InvalidManualCatalogMovieException();
    var pt=text(edit.portugueseTitle(),150);
    var en=text(edit.englishTitle(),150);
    var original=text(edit.originalTitle(),150);
    if(pt==null && en==null && original==null)throw new InvalidManualCatalogMovieException();
    if(edit.runtime()!=null && (edit.runtime()<1 || edit.runtime()>999))throw new InvalidManualCatalogMovieException();
    if(edit.releaseDate()!=null && (edit.releaseDate().getYear()<1 || edit.releaseDate().getYear()>9999))
      throw new InvalidManualCatalogMovieException();
    var unique=new HashSet<Long>();
    for(var genre:edit.genres()) if(genre==null || genre<1 || !unique.add(genre))
      throw new InvalidManualCatalogMovieException();
    var imdb=text(edit.imdbId(),255);
    if(imdb!=null&&!imdb.matches("tt[0-9]{1,20}"))throw new InvalidManualCatalogMovieException();
    return metadata.update(actor.userId(),movie,new Edit(pt,en,original,text(edit.director(),150),
        link(edit.urlImage(),true),link(edit.portugueseUrlTrailer(),false),link(edit.englishUrlTrailer(),false),
        text(edit.description(),4000),edit.releaseDate(),edit.tmdbId(),imdb,edit.runtime(),unique.stream().sorted().toList()));
  }

  private void validateActor(Admin actor) {
    if(actor==null || !actor.enabled() || actor.userId()==null)throw new ManualCatalogForbiddenException();
  }

  private String text(String input,int max) {
    if(input==null || input.isBlank())return null;
    var value=input.strip();
    if(value.codePointCount(0,value.length())>max || value.codePoints().anyMatch(cp->
        Character.isISOControl(cp)&&!(cp=='\n'||cp=='\r'||cp=='\t')))
      throw new InvalidManualCatalogMovieException();
    return value;
  }

  private String link(String input,boolean relative) {
    var value=text(input,2048);
    if(value==null)return null;
    try {
      var uri=URI.create(value);
      if(relative && value.startsWith("/") && !value.startsWith("//") && uri.getRawAuthority()==null)return value;
      if("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost()!=null && uri.getUserInfo()==null)return value;
    } catch(IllegalArgumentException ignored) { }
    throw new InvalidManualCatalogMovieException();
  }
}
