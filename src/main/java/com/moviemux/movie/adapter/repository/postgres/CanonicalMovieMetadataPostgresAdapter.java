package com.moviemux.movie.adapter.repository.postgres;

import com.moviemux.movie.domain.exception.InvalidManualCatalogMovieException;
import com.moviemux.movie.domain.exception.ManualCatalogForbiddenException;
import com.moviemux.movie.domain.exception.CanonicalMovieNotFoundException;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Genre;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.View;
import com.moviemux.movie.domain.repository.CanonicalMovieMetadataRepository;
import com.moviemux.user.domain.model.Role;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CanonicalMovieMetadataPostgresAdapter implements CanonicalMovieMetadataRepository {
  private final NamedParameterJdbcTemplate jdbc;

  public CanonicalMovieMetadataPostgresAdapter(NamedParameterJdbcTemplate jdbc) {
    this.jdbc=jdbc;
  }

  private void authorize(UUID actor,boolean lock) {
    var authorized=jdbc.queryForList("""
        select u.id from "user" u join user_statistics s on s.user_id=u.id and s.consecutive_failed_login_attempts<10
        join user_roles r on r.user_id=u.id and r.roles=:role where u.id=:actor
        """+(lock?" for key share of u for share of s,r":""),Map.of("role",Role.ADM.getCode(),"actor",actor),UUID.class);
    if(authorized.isEmpty())throw new ManualCatalogForbiddenException();
  }

  @Override
  public View find(UUID actor,UUID movie) {
    authorize(actor,false);
    return read(movie);
  }

  @Override
  public View update(UUID actor,UUID movie,Edit edit) {
    authorize(actor,true);
    var locked=jdbc.query("select tmdb_id,legacy_eligible from movie where id=:movie for update",
        Map.of("movie",movie),(rs,n)->new Identity(rs.getObject("tmdb_id",Long.class),rs.getBoolean("legacy_eligible")));
    if(locked.isEmpty())throw new CanonicalMovieNotFoundException();
    var actual=locked.getFirst();
    if(edit.tmdbId()!=null && !edit.tmdbId().equals(actual.tmdbId()))throw new InvalidManualCatalogMovieException();
    if(actual.legacy() && (edit.portugueseTitle()==null || edit.englishTitle()==null ||
        edit.director()==null || edit.description()==null))throw new InvalidManualCatalogMovieException();
    if(!edit.genres().isEmpty() && jdbc.queryForList("select id from movie_genre where id in (:genres) order by id for key share",
        Map.of("genres",edit.genres()),Long.class).size()!=edit.genres().size())throw new InvalidManualCatalogMovieException();
    var params=new MapSqlParameterSource()
        .addValue("movie",movie).addValue("pt",edit.portugueseTitle()).addValue("en",edit.englishTitle())
        .addValue("original",edit.originalTitle()).addValue("director",edit.director())
        .addValue("image",edit.urlImage()).addValue("ptTrailer",edit.portugueseUrlTrailer())
        .addValue("enTrailer",edit.englishUrlTrailer()).addValue("description",edit.description())
        .addValue("released",edit.releaseDate()).addValue("runtime",edit.runtime()).addValue("imdb",edit.imdbId());
    jdbc.update("""
        update movie set portuguese_title=:pt,english_title=:en,original_title=:original,director=:director,
          url_image=:image,portuguese_url_trailer=:ptTrailer,english_url_trailer=:enTrailer,
          description=:description,release_date=:released,runtime=:runtime,imdb_id=:imdb,updated_at=clock_timestamp(),metadata_manual_override=true
        where id=:movie
        """,params);
    jdbc.update("delete from movies_genres where movie_id=:movie",params);
    for(Long genre:edit.genres())jdbc.update("insert into movies_genres(movie_id,genre_id) values (:movie,:genre)",
        Map.of("movie",movie,"genre",genre));
    return read(movie);
  }

  private View read(UUID movie) {
    var params=Map.of("movie",movie);
    var genres=jdbc.query("""
        select distinct g.id,g.name,g.tmdb_id from movies_genres mg join movie_genre g on g.id=mg.genre_id
          where mg.movie_id=:movie order by g.name,g.id
        """,params,(rs,n)->new Genre(rs.getLong("id"),rs.getString("name"),rs.getObject("tmdb_id",Long.class)));
    var result=jdbc.query("""
        select id,portuguese_title,english_title,original_title,director,url_image,portuguese_url_trailer,
          english_url_trailer,description,description_en,release_date,tmdb_id,imdb_id,runtime from movie where id=:movie
        """,params,(rs,n)->new View(rs.getObject("id",UUID.class),rs.getString("portuguese_title"),rs.getString("english_title"),
        rs.getString("original_title"),rs.getString("director"),rs.getString("url_image"),rs.getString("portuguese_url_trailer"),
        rs.getString("english_url_trailer"),rs.getString("description"),rs.getObject("release_date",LocalDate.class),
        rs.getObject("tmdb_id",Long.class),rs.getString("imdb_id"),rs.getObject("runtime",Integer.class),genres,rs.getString("description_en")));
    if(result.isEmpty())throw new CanonicalMovieNotFoundException();
    return result.getFirst();
  }

  private record Identity(Long tmdbId, boolean legacy) {}
}
