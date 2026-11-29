# Optional provider backdrop
Pass through the upstream summary's optional backdrop_path value only when a safe TMDB-compatible relative path is present. Continue returning existing metadata regardless of missing/invalid backdrop. Do not add provider calls or persist image data.
