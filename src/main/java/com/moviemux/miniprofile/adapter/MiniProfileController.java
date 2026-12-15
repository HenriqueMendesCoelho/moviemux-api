package com.moviemux.miniprofile.adapter;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.moviemux.miniprofile.domain.MiniProfile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestHeader;

@RestController
public class MiniProfileController {
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Response(String displayName, String avatarUrl, String memberSince, long level,
      int progress, Badge progressionBadge, List<MiniProfile.PublicWatchlist> publicWatchlists,
      @JsonInclude(JsonInclude.Include.NON_NULL) Long watchlistFollowerCount) {
    static Response from(MiniProfile profile) {
      return new Response(profile.displayName(), profile.avatarUrl(), profile.memberSince(), profile.level(),
          profile.progress(), new Badge(profile.progressionBadge().highestLevelBadge(),
              profile.progressionBadge().legacyBadge()), profile.publicWatchlists(), profile.watchlistFollowerCount());
    }
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record Badge(Integer highestLevelBadge, boolean legacyBadge) {}

  private final MiniProfilePostgres profiles;
  public MiniProfileController(MiniProfilePostgres profiles) {
    this.profiles = profiles;
  }

  @GetMapping("/mini-profiles/movie-review/{collection}/{entry}/{round}/{reference}")
  public ResponseEntity<Response> get(
      @PathVariable UUID collection, @PathVariable UUID entry, @PathVariable UUID round,
      @PathVariable UUID reference, @AuthenticationPrincipal(expression = "userid") UUID viewer,
      @AuthenticationPrincipal UserDetails principal,
      @RequestHeader(name = "X-MovieMux-Profile-Follower-Count", defaultValue = "false") boolean includeFollowers) {
    if (!active(viewer, principal)) return notFound();
    return respond(profiles.movieReview(viewer, collection, entry, round, reference, includeFollowers));
  }

  @GetMapping("/mini-profiles/friend/{reference}")
  public ResponseEntity<Response> friend(@PathVariable UUID reference,
      @AuthenticationPrincipal(expression = "userid") UUID viewer,
      @AuthenticationPrincipal UserDetails principal,
      @RequestHeader(name = "X-MovieMux-Profile-Follower-Count", defaultValue = "false") boolean includeFollowers) {
    if (!active(viewer, principal)) return notFound();
    return respond(profiles.friend(viewer, reference, includeFollowers));
  }

  @GetMapping("/mini-profiles/recommendation/{reference}")
  public ResponseEntity<Response> recommendation(@PathVariable UUID reference,
      @AuthenticationPrincipal(expression = "userid") UUID viewer,
      @AuthenticationPrincipal UserDetails principal,
      @RequestHeader(name = "X-MovieMux-Profile-Follower-Count", defaultValue = "false") boolean includeFollowers) {
    if (!active(viewer, principal)) return notFound();
    return respond(profiles.recommendation(viewer, reference, includeFollowers));
  }

  @GetMapping("/mini-profiles/watchlist-follower/{list}/{reference}")
  public ResponseEntity<Response> watchlistFollower(@PathVariable UUID list, @PathVariable UUID reference,
      @AuthenticationPrincipal(expression = "userid") UUID viewer,
      @AuthenticationPrincipal UserDetails principal,
      @RequestHeader(name = "X-MovieMux-Profile-Follower-Count", defaultValue = "false") boolean includeFollowers) {
    if (!active(viewer, principal)) return notFound();
    return respond(profiles.watchlistFollower(viewer, list, reference, includeFollowers));
  }

  private static boolean active(UUID viewer, UserDetails principal) {
    return viewer != null && principal != null && principal.isEnabled() && principal.isAccountNonLocked()
        && principal.isAccountNonExpired() && principal.isCredentialsNonExpired();
  }

  private static ResponseEntity<Response> respond(Optional<MiniProfile> result) {
    return result.map(profile -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Response.from(profile)))
        .orElseGet(MiniProfileController::notFound);
  }

  private static ResponseEntity<Response> notFound() {
    return ResponseEntity.status(404).cacheControl(CacheControl.noStore()).build();
  }
}
