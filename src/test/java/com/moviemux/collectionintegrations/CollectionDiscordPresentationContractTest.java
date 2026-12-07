package com.moviemux.collectionintegrations;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.moviemux.ranking.adapter.controller.CollectionDiscordPresentationController;
import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.model.CollectionDiscordPresentation;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.port.CollectionIntegrationCommands;
import com.moviemux.ranking.domain.usecase.impl.CollectionIntegrationsUseCaseImpl;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.UserDetails;

class CollectionDiscordPresentationContractTest {
  private final CollectionIntegrationCommands commands=mock(CollectionIntegrationCommands.class);
  private final CollectionIntegrationsUseCaseImpl useCase=new CollectionIntegrationsUseCaseImpl(commands);
  private final CollectionDiscordPresentationController controller=new CollectionDiscordPresentationController(useCase);
  private final UUID owner=UUID.randomUUID(), ranking=UUID.randomUUID();

  private UserDetails principal() {
    var value=mock(UserDetails.class);
    when(value.isEnabled()).thenReturn(true);
    when(value.isAccountNonExpired()).thenReturn(true);
    when(value.isAccountNonLocked()).thenReturn(true);
    when(value.isCredentialsNonExpired()).thenReturn(true);
    return value;
  }

  @Test void strictWireContractAndNullClearing() throws Exception {
    var mapper=new ObjectMapper().setSerializationInclusion(JsonInclude.Include.NON_NULL)
        .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    var absent=new CollectionDiscordPresentation(null,null);
    when(commands.presentation(ranking,owner)).thenReturn(absent);
    var response=controller.get(ranking,owner,principal());
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(mapper.readTree(mapper.writeValueAsBytes(response.getBody())))
        .isEqualTo(mapper.readTree("{\"role_id\":null,\"bot_name\":null}"));
    var options=new CollectionDiscordPresentation("123456789012345678","CineKronusBot");
    when(commands.configurePresentation(ranking,owner,options)).thenReturn(options);
    var patched=controller.patch(ranking,"{\"role_id\":\"123456789012345678\",\"bot_name\":\"CineKronusBot\"}",owner,principal());
    assertThat(patched.getStatusCode().value()).isEqualTo(200);
    assertThat(mapper.readTree(mapper.writeValueAsBytes(patched.getBody())))
        .isEqualTo(mapper.readTree("{\"role_id\":\"123456789012345678\",\"bot_name\":\"CineKronusBot\"}"));
    when(commands.configurePresentation(ranking,owner,absent)).thenReturn(absent);
    assertThat(controller.patch(ranking,"{\"role_id\":null,\"bot_name\":null}",owner,principal()).getBody())
        .isEqualTo(response.getBody());
  }

  @Test void rejectsInvalidTypesLengthsDuplicateKeysAndUnknownFieldsBeforePersistence() {
    for(String invalid:List.of("{}", "{\"role_id\":null}", "{\"role_id\":123456789012345678,\"bot_name\":null}",
        "{\"role_id\":\"@everyone\",\"bot_name\":null}", "{\"role_id\":null,\"bot_name\":true}",
        "{\"role_id\":null,\"bot_name\":null,\"extra\":null}",
        "{\"role_id\":null,\"role_id\":null,\"bot_name\":null}",
        "{\"role_id\":null,\"bot_name\":null} {}",
        "{\"role_id\":null,\"bot_name\":\"  \"}",
        "{\"role_id\":null,\"bot_name\":\"bad\\nname\"}",
        "{\"role_id\":null,\"bot_name\":\""+ "x".repeat(81)+"\"}")) {
      assertThatThrownBy(()->controller.patch(ranking,invalid,owner,principal()))
          .isInstanceOfSatisfying(CollectionIntegrationException.class,
              e->assertThat(e.reason()).isEqualTo(CollectionIntegrationException.Reason.INVALID_PRESENTATION));
    }
    assertThatThrownBy(()->useCase.configurePresentation(new RankingActor(owner,false),ranking,new CollectionDiscordPresentation(null,null)))
        .isInstanceOf(RankingAccessDeniedException.class);
    verifyNoInteractions(commands);
    assertThat(new CollectionDiscordPresentation(null,"🎬".repeat(80)).botName().codePointCount(0,160)).isEqualTo(80);
  }
}
