package com.moviemux.movie.adapter.repository.jpa;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

import com.moviemux.movie.adapter.repository.postgres.entity.MovieNoteEntity;
import com.moviemux.movie.adapter.repository.postgres.entity.MovieNoteKeyEntity;

public interface MovieNoteJpaRepository extends JpaRepository<MovieNoteEntity, MovieNoteKeyEntity> {

  List<MovieNoteEntity> findAllByIdMovieId(UUID movieId);

}
