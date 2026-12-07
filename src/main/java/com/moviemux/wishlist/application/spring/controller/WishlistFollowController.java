package com.moviemux.wishlist.application.spring.controller;

import com.moviemux.wishlist.adapter.repository.postgres.WishlistFollowPostgres;
import com.moviemux.wishlist.domain.model.FollowedWishlist;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/user/wishlist")
public class WishlistFollowController {
  private final WishlistFollowPostgres store;
  public WishlistFollowController(WishlistFollowPostgres store) {
    this.store = store;
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record SummaryResponse(UUID id, String name, String ownerName, long movieCount,
      boolean muted, OffsetDateTime followedAt, OffsetDateTime updatedAt) {
    static SummaryResponse from(FollowedWishlist.Summary row) {
      return new SummaryResponse(row.id(), row.name(), row.ownerName(), row.movieCount(),
          row.muted(), row.followedAt(), row.updatedAt());
    }
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record PageResponse(List<SummaryResponse> items, UUID nextCursor) {}

  @GetMapping("/followed")
  public ResponseEntity<PageResponse> list(
      HttpServletRequest request, @AuthenticationPrincipal(expression = "userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    UUID actor = actor(id, principal);
    query(request, Set.of("after", "limit"));
    String limit = request.getParameter("limit");
    if (limit != null && (!limit.matches("[1-9][0-9]?") || Integer.parseInt(limit) > 50))
      throw new Invalid();
    String after = request.getParameter("after");
    var page = store.list(actor, after == null ? null : uuid(after),
        limit == null ? 20 : Integer.parseInt(limit));
    return ok(new PageResponse(page.items().stream().map(SummaryResponse::from).toList(), page.nextCursor()));
  }

  @GetMapping("/{listId}/followers")
  public ResponseEntity<FollowerPageResponse> followers(
      @PathVariable String listId, HttpServletRequest request,
      @AuthenticationPrincipal(expression = "userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    UUID actor = actor(id, principal);
    query(request, Set.of("after", "limit"));
    String limit = request.getParameter("limit");
    if (limit != null && (!limit.matches("[1-9][0-9]?") || Integer.parseInt(limit) > 50)) throw new Invalid();
    String after = request.getParameter("after");
    var page = store.followers(actor, uuid(listId), after == null ? null : uuid(after),
        limit == null ? 20 : Integer.parseInt(limit));
    if (page == null) throw new Missing();
    return ok(new FollowerPageResponse(page.items().stream().map(row ->
        new FollowerResponse(row.id(),row.name(),row.avatarUrl())).toList(),page.nextCursor()));
  }

  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record FollowerResponse(UUID id,String name,String avatarUrl) {}
  @JsonInclude(JsonInclude.Include.ALWAYS)
  public record FollowerPageResponse(List<FollowerResponse> items, UUID nextCursor) {}

  @GetMapping("/{listId}/follow")
  public ResponseEntity<FollowedWishlist.Status> status(
      @PathVariable String listId, HttpServletRequest request,
      @AuthenticationPrincipal(expression = "userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    query(request, Set.of());
    var status = store.status(actor(id, principal), uuid(listId));
    if (status == null) throw new Missing();
    return ok(status);
  }

  @PutMapping("/{listId}/follow")
  public ResponseEntity<FollowedWishlist.Status> follow(
      @PathVariable String listId, HttpServletRequest request,
      @RequestBody(required = false) Map<String, Object> body,
      @AuthenticationPrincipal(expression = "userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    query(request, Set.of());
    Boolean muted = null;
    if (body != null && !body.isEmpty()) {
      if (body.size() != 1 || !(body.get("muted") instanceof Boolean value)) throw new Invalid();
      muted = value;
    }
    var status = store.follow(actor(id, principal), uuid(listId), muted);
    if (status == null) throw new Missing();
    return ok(status);
  }

  @DeleteMapping("/{listId}/follow")
  public ResponseEntity<Void> unfollow(
      @PathVariable String listId, HttpServletRequest request,
      @AuthenticationPrincipal(expression = "userid") UUID id,
      @AuthenticationPrincipal UserDetails principal) {
    query(request, Set.of());
    store.unfollow(actor(id, principal), uuid(listId));
    return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
  }

  private static UUID uuid(String value) {
    if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"))
      throw new Invalid();
    return UUID.fromString(value);
  }

  private static UUID actor(UUID id, UserDetails principal) {
    if (id == null || principal == null || !principal.isEnabled() || !principal.isAccountNonLocked()
        || !principal.isAccountNonExpired() || !principal.isCredentialsNonExpired()) throw new Missing();
    return id;
  }

  private static void query(HttpServletRequest request, Set<String> allowed) {
    for (var entry : request.getParameterMap().entrySet()) {
      if (!allowed.contains(entry.getKey()) || entry.getValue().length != 1) throw new Invalid();
    }
  }

  private static <T> ResponseEntity<T> ok(T value) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
  }
  private static class Invalid extends RuntimeException {}
  private static class Missing extends RuntimeException {}

  @ExceptionHandler(Invalid.class)
  ResponseEntity<Map<String, String>> invalid() { return error(400, "invalid_request"); }
  @ExceptionHandler(Missing.class)
  ResponseEntity<Map<String, String>> missing() { return error(404, "not_found"); }
  @ExceptionHandler({DataAccessException.class, TransactionException.class})
  ResponseEntity<Map<String, String>> unavailable() { return error(500, "operation_failed"); }

  private static ResponseEntity<Map<String, String>> error(int status, String code) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
        .body(Map.of("code", "watchlist_follow." + code));
  }
}
