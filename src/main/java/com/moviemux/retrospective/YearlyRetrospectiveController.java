package com.moviemux.retrospective;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/retrospectives")
public class YearlyRetrospectiveController {
  private final YearlyRetrospectiveRepository repository;

  public YearlyRetrospectiveController(YearlyRetrospectiveRepository repository) {
    this.repository = repository;
  }

  @GetMapping("/me")
  public ResponseEntity<?> me(@RequestParam int year,
      @AuthenticationPrincipal(expression = "userid") UUID actor, @AuthenticationPrincipal UserDetails principal) {
    return read(actor, principal, null, year);
  }

  @GetMapping("/collections/{collection}")
  public ResponseEntity<?> collection(@PathVariable UUID collection, @RequestParam int year,
      @AuthenticationPrincipal(expression = "userid") UUID actor, @AuthenticationPrincipal UserDetails principal) {
    return read(actor, principal, collection, year);
  }

  private ResponseEntity<?> read(UUID actor, UserDetails principal, UUID collection, int year) {
    if (actor == null || principal == null || !principal.isEnabled() || !principal.isAccountNonLocked()
        || !principal.isAccountNonExpired() || !principal.isCredentialsNonExpired()) return denied();
    OffsetDateTime now = OffsetDateTime.now(Clock.systemUTC());
    if (year > now.getYear() || year < now.getYear()-9) {
      return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
          .body(Map.of("code", "retrospective.invalid_year"));
    }
    boolean partial = year == now.getYear();
    var start = OffsetDateTime.of(year,1,1,0,0,0,0,ZoneOffset.UTC);
    var end = partial ? now : start.plusYears(1);
    var value = repository.find(actor, collection, year, start, end, partial);
    if (value.isEmpty()) return denied();
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value.get());
  }

  private ResponseEntity<Map<String,String>> denied() {
    return ResponseEntity.status(HttpStatus.NOT_FOUND).cacheControl(CacheControl.noStore())
        .body(Map.of("code", "retrospective.not_found"));
  }
}
