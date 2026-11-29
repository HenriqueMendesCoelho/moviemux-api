package com.moviemux.movie.domain.usecase;

import com.moviemux.movie.domain.model.CanonicalMovieMetadata.Edit;
import com.moviemux.movie.domain.model.CanonicalMovieMetadata.View;
import com.moviemux.movie.domain.model.ManualCanonicalMovie.Admin;
import java.util.UUID;

public interface ManageCanonicalMovieMetadata {
  View find(Admin actor,UUID movie);
  View update(Admin actor,UUID movie,Edit edit);
}
