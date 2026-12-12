package com.moviemux.notifications;

import com.moviemux.notifications.adapter.NotificationController;
import com.moviemux.notifications.adapter.NotificationPostgres;
import com.moviemux.notifications.domain.NotificationView;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.userdetails.User;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class NotificationControllerTest {
    private final NotificationPostgres store=mock(NotificationPostgres.class);
    private final NotificationController controller=new NotificationController(store);
    private final UUID actor=UUID.randomUUID();
    private final User principal=new User("fixture","synthetic",List.of());
    @Test void pageUsesAuthenticatedAccountAndNoStore() {
        when(store.list(actor,null,20)).thenReturn(new NotificationView.Page(List.of(),null));
        var result=controller.page(new MockHttpServletRequest(),actor,principal);
        assertThat(result.getStatusCode().value()).isEqualTo(200);
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        verify(store).list(actor,null,20);
    }
    @Test void ownerFieldIsNegotiatedWithoutChangingLegacyWireShape() {
        UUID id=UUID.randomUUID();
        var notices=List.of(
            new NotificationView.Item(UUID.randomUUID(),NotificationView.Kind.WATCHLIST_MOVIE_ADDED,
                OffsetDateTime.now(),true,"Film","Shared",id,id,"List owner"),
            new NotificationView.Item(UUID.randomUUID(),NotificationView.Kind.WATCHLIST_FOLLOWED,
                OffsetDateTime.now(),true,"Follower","Shared",id,id,null));
        when(store.list(actor,null,20)).thenReturn(new NotificationView.Page(notices,null));
        var json=new ObjectMapper().findAndRegisterModules().setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
        var request=new MockHttpServletRequest();
        var legacy=json.valueToTree(controller.page(request,actor,principal).getBody());
        assertThat(legacy.path("items").get(0).has("watchlist_owner_name")).isFalse();
        request.addHeader("X-MovieMux-Notification-Owner","1");
        var optedIn=json.valueToTree(controller.page(request,actor,principal).getBody());
        assertThat(optedIn.path("items").get(0).path("watchlist_owner_name").asText()).isEqualTo("List owner");
        assertThat(optedIn.path("items").get(1).has("watchlist_owner_name")).isFalse();
    }
    @Test void invalidLimitDuplicateInputAndMissingPrincipalFailBeforeRepository() {
        var tooMany=new MockHttpServletRequest();tooMany.setParameter("limit","51");
        assertThatThrownBy(()->controller.page(tooMany,actor,principal)).isInstanceOf(RuntimeException.class);
        var duplicated=new MockHttpServletRequest();duplicated.setParameter("limit","1","2");
        assertThatThrownBy(()->controller.page(duplicated,actor,principal)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(()->controller.count(new MockHttpServletRequest(),null,principal)).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(store);
    }
    @Test void readRequiresConfirmedEligibleAccountRecord() {
        UUID id=UUID.randomUUID();
        when(store.markRead(actor,id)).thenReturn(false,true);
        assertThatThrownBy(()->controller.read(id.toString(),new MockHttpServletRequest(),actor,principal))
            .isInstanceOf(RuntimeException.class);
        assertThat(controller.read(id.toString(),new MockHttpServletRequest(),actor,principal).getStatusCode().value()).isEqualTo(204);
        verify(store,times(2)).markRead(actor,id);
    }
}
