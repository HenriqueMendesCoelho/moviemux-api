package com.moviemux.notifications.adapter;

import com.moviemux.notifications.domain.NotificationView;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.OffsetDateTime;
import java.util.List;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/notifications")
public class NotificationController {
    private static final Pattern UUID_PATTERN=Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private final NotificationPostgres store;
    public NotificationController(NotificationPostgres store) { this.store=store; }
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record ItemResponse(UUID notificationId,NotificationView.Kind kind,OffsetDateTime createdAt,boolean unread,
        String title,String collectionName,UUID scopeId,UUID targetId,
        @JsonInclude(JsonInclude.Include.NON_NULL) String watchlistOwnerName) {
        static ItemResponse from(NotificationView.Item item,boolean includeWatchlistOwner) {
            return new ItemResponse(item.notificationId(),item.kind(),item.createdAt(),item.unread(),
                item.title(),item.collectionName(),item.scopeId(),item.targetId(),
                includeWatchlistOwner && item.kind()==NotificationView.Kind.WATCHLIST_MOVIE_ADDED
                    ? item.watchlistOwnerName() : null);
        }
    }
    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record PageResponse(List<ItemResponse> items,UUID nextCursor) {}


    @GetMapping
    public ResponseEntity<PageResponse> page(HttpServletRequest request,
        @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
        UUID actor=actor(id,principal);
        validate(request,Set.of("after","limit"));
        String limit=request.getParameter("limit");
        if(limit!=null && (!limit.matches("[1-9][0-9]?") || Integer.parseInt(limit)>50))throw new Invalid();
        String after=request.getParameter("after");
        var page=store.list(actor,after==null?null:uuid(after),limit==null?20:Integer.parseInt(limit));
        boolean includeWatchlistOwner="1".equals(request.getHeader("X-MovieMux-Notification-Owner"));
        return ok(new PageResponse(page.items().stream().map(item->ItemResponse.from(item,includeWatchlistOwner)).toList(),page.nextCursor()));
    }

    @GetMapping("/unread-count")
    public ResponseEntity<NotificationView.Count> count(HttpServletRequest request,
        @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
        UUID actor=actor(id,principal);
        validate(request,Set.of());
        return ok(new NotificationView.Count(store.unread(actor)));
    }

    @PostMapping("/{notificationId}/read")
    public ResponseEntity<Void> read(@PathVariable String notificationId,HttpServletRequest request,
        @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
        UUID actor=actor(id,principal);
        validate(request,Set.of());
        if(!store.markRead(actor,uuid(notificationId)))throw new Missing();
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping("/read-all")
    public ResponseEntity<Void> readAll(HttpServletRequest request,
        @AuthenticationPrincipal(expression="userid") UUID id,@AuthenticationPrincipal UserDetails principal) {
        UUID actor=actor(id,principal);
        validate(request,Set.of());
        store.markAllRead(actor);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static <T> ResponseEntity<T> ok(T value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }
    private static UUID actor(UUID id,UserDetails principal) {
        if(id==null||principal==null||!principal.isEnabled()||!principal.isAccountNonLocked()
            ||!principal.isAccountNonExpired()||!principal.isCredentialsNonExpired())throw new Missing();
        return id;
    }
    private static UUID uuid(String value) {
        if(value==null||!UUID_PATTERN.matcher(value).matches())throw new Invalid();
        return UUID.fromString(value);
    }
    private static void validate(HttpServletRequest request,Set<String> allowed) {
        for(var e:request.getParameterMap().entrySet()) {
            if(!allowed.contains(e.getKey())||e.getValue().length!=1)throw new Invalid();
        }
        if(request.getContentLengthLong()>0||request.getHeader("Transfer-Encoding")!=null)throw new Invalid();
        try { if(request.getInputStream().read()!=-1)throw new Invalid(); }
        catch(IOException e) { throw new Invalid(); }
    }
    private static class Invalid extends RuntimeException {}
    private static class Missing extends RuntimeException {}
    @ExceptionHandler(Invalid.class)
    ResponseEntity<Map<String,String>> invalid() { return error(400,"invalid_request"); }
    @ExceptionHandler(Missing.class)
    ResponseEntity<Map<String,String>> missing() { return error(404,"not_found"); }
    @ExceptionHandler({DataAccessException.class,TransactionException.class})
    ResponseEntity<Map<String,String>> unavailable() { return error(500,"operation_failed"); }
    private static ResponseEntity<Map<String,String>> error(int status,String code) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code","notification."+code));
    }
}
