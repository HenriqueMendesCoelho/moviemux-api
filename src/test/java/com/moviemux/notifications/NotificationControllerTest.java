package com.moviemux.notifications;

import com.moviemux.notifications.adapter.NotificationController;
import com.moviemux.notifications.adapter.NotificationPostgres;
import com.moviemux.notifications.domain.NotificationView;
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
