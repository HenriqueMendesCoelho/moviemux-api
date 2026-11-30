package com.moviemux.ranking;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.assertj.core.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.moviemux.ranking.adapter.controller.RankingAdmissionController;
import com.moviemux.ranking.adapter.controller.RankingShareController;
import com.moviemux.ranking.domain.exception.RankingAccessDeniedException;
import com.moviemux.ranking.domain.exception.RankingShareUnavailableException;
import com.moviemux.ranking.domain.model.RankingActor;
import com.moviemux.ranking.domain.model.RankingAdmission;
import com.moviemux.ranking.domain.model.RankingShareToken;
import com.moviemux.ranking.domain.port.RankingAdmissionRequests;
import com.moviemux.ranking.domain.port.RankingShareSettings;
import com.moviemux.ranking.domain.port.SharedRankingAdmission;
import com.moviemux.ranking.domain.usecase.ManageRankingInvitationsUseCase;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class RankingAdmissionAndShareControllerTest {
  private static final UUID RANK=new UUID(0,1),ACTOR=new UUID(0,2),REQUEST=new UUID(0,3);
  private static final String BASE="/rankings/"+RANK;
  private final RankingAdmissionRequests requests=mock(RankingAdmissionRequests.class);
  private final ManageRankingInvitationsUseCase invites=mock(ManageRankingInvitationsUseCase.class);
  private final RankingShareSettings shares=mock(RankingShareSettings.class);
  private final SharedRankingAdmission shared=mock(SharedRankingAdmission.class);
  private ValidatorFactory validator;
  private MockMvc mvc;
  @BeforeEach void setup() {
    validator=Validation.buildDefaultValidatorFactory();
    var json=new ObjectMapper().registerModule(new JavaTimeModule()).setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    mvc=MockMvcBuilders.standaloneSetup(new RankingAdmissionController(requests,invites,validator.getValidator()),new RankingShareController(shares,shared))
      .setMessageConverters(new MappingJackson2HttpMessageConverter(json))
      .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
    var principal=new RankingVisibilitySettingsControllerTest.Principal(ACTOR,true,true,true,true);
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(principal,null,"ROLE_ADM"));
  }
  @AfterEach void clear(){ SecurityContextHolder.clearContext();validator.close(); }

  @Test void settingsAndDiscoveryUseAuthoritativePrincipalAndMinimalReceipts() throws Exception {
    when(requests.settings(RANK,ACTOR)).thenReturn(new RankingAdmissionRequests.Settings(RankingAdmission.APPROVAL,1));
    when(requests.set(RANK,ACTOR,RankingAdmission.OPEN)).thenReturn(new RankingAdmissionRequests.Settings(RankingAdmission.OPEN,1));
    when(requests.discover(RANK,ACTOR)).thenReturn(new RankingAdmissionRequests.Discovery(RankingAdmission.OPEN,RankingAdmissionRequests.State.PENDING));
    when(requests.list(RANK,ACTOR)).thenReturn(List.of(new RankingAdmissionRequests.Request(REQUEST,"Synthetic applicant",OffsetDateTime.parse("2026-01-01T12:00:00Z"))));
    mvc.perform(get(BASE+"/settings/admission")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
      .andExpect(content().json("{\"admission\":\"APPROVAL\",\"pending_count\":1}",true));
    mvc.perform(put(BASE+"/settings/admission").contentType(MediaType.APPLICATION_JSON).content("{\"admission\":\"OPEN\",\"confirm\":true}"))
      .andExpect(status().isOk()).andExpect(content().json("{\"admission\":\"OPEN\",\"pending_count\":1}",true));
    mvc.perform(get(BASE+"/admission")).andExpect(status().isOk()).andExpect(content().json("{\"admission\":\"OPEN\",\"state\":\"PENDING\"}",true));
    mvc.perform(get(BASE+"/waitlist")).andExpect(status().isOk()).andExpect(jsonPath("$[0].request_id").value(REQUEST.toString()))
      .andExpect(jsonPath("$[0].display_name").value("Synthetic applicant")).andExpect(jsonPath("$[0].email").doesNotExist());
    verify(requests).settings(RANK,ACTOR);verify(requests).set(RANK,ACTOR,RankingAdmission.OPEN);verify(requests).discover(RANK,ACTOR);verify(requests).list(RANK,ACTOR);
  }

  @Test void malformedAndExtraneousAdmissionNeverReachStorage() throws Exception {
    for(String body:List.of("{}","{\"admission\":\"OPEN\",\"confirm\":false}","{\"admission\":\"OPEN\",\"confirm\":true,\"id\":1}",
        "{\"admission\":\"OPEN\",\"admission\":\"APPROVAL\",\"confirm\":true}"))
      mvc.perform(put(BASE+"/settings/admission").contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
    mvc.perform(post(BASE+"/waitlist?actor=wrong")).andExpect(status().isBadRequest());
    mvc.perform(post(BASE+"/invitations/email").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"malformed\"}")).andExpect(status().isBadRequest());
    verifyNoInteractions(requests,invites);
    mvc.perform(post(BASE+"/invitations/email").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\" Person@example.INVALID \"}"))
      .andExpect(status().isAccepted()).andExpect(content().string(""));
    verify(invites).issueEmail(new RankingActor(ACTOR,true),RANK,"person@example.invalid");
  }

  @Test void shareErrorsAreRedactedAndTokenRequired() throws Exception {
    String token=RankingShareToken.generate();
    when(shares.current(RANK,ACTOR)).thenThrow(new RankingShareUnavailableException());
    mvc.perform(get(BASE+"/settings/share")).andExpect(status().isServiceUnavailable()).andExpect(header().string("Cache-Control","no-store"))
      .andExpect(content().json("{\"code\":\"ranking.share_unavailable\"}",true));
    mvc.perform(post(BASE+"/settings/share/rotate").contentType(MediaType.APPLICATION_JSON).content("{\"confirm\":false}")).andExpect(status().isBadRequest());
    mvc.perform(get("/rankings/shared/admission")).andExpect(status().isNotFound());
    mvc.perform(post("/rankings/shared/join").header("X-MovieMux-Share",token,token)).andExpect(status().isNotFound());
    verifyNoInteractions(shared);verify(shares,never()).rotate(any(),any());
    when(shared.discover(token,ACTOR)).thenReturn(new RankingAdmissionRequests.Discovery(RankingAdmission.INVITATION,RankingAdmissionRequests.State.NONE));
    mvc.perform(get("/rankings/shared/admission").header("X-MovieMux-Share",token)).andExpect(status().isOk())
      .andExpect(content().json("{\"admission\":\"INVITATION\",\"state\":\"NONE\"}",true));
    doThrow(new RankingAccessDeniedException()).when(shared).join(token,ACTOR);
    mvc.perform(post("/rankings/shared/join").header("X-MovieMux-Share",token)).andExpect(status().isNotFound());
  }
}
