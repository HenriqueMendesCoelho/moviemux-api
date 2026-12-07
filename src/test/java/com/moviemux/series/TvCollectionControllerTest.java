package com.moviemux.series;

import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.moviemux.series.adapter.controller.*;
import com.moviemux.series.domain.exception.*;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.model.TvCollections.*;
import com.moviemux.series.domain.repository.*;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TvCollectionControllerTest {
  private static final UUID USER=new UUID(0,1),COLLECTION=new UUID(0,2),ENTRY=new UUID(0,3),SERIES=new UUID(0,4),
    SEASON=new UUID(0,5),EPISODE=new UUID(0,6);
  private static final String BASE="/tv/collections/"+COLLECTION;
  private final TvCollectionMembership membership=mock(TvCollectionMembership.class);
  private final TvCollectionContent content=mock(TvCollectionContent.class);
  private final TvCatalogProvider provider=mock(TvCatalogProvider.class);
  private MockMvc mvc;private ValidatorFactory validator;
  public static class Principal extends User{
    public Principal(){super("synthetic","unused",true,true,true,true,List.of());}
    public UUID getUserid(){return USER;}
  }
  @BeforeEach void setup(){
    validator=Validation.buildDefaultValidatorFactory();
    var json=new ObjectMapper().registerModule(new JavaTimeModule()).setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    mvc=MockMvcBuilders.standaloneSetup(new TvCollectionsController(membership,validator.getValidator()),new TvCollectionContentController(content,provider))
      .setControllerAdvice(new TvCollectionErrorAdvice()).setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
      .setMessageConverters(new MappingJackson2HttpMessageConverter(json)).build();
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(new Principal(),null,"ROLE_USER"));
  }
  @AfterEach void cleanup(){SecurityContextHolder.clearContext();validator.close();}

  @Test void privateCreateAndMemberSettingsUseExactInputs()throws Exception{
    var summary=new Summary(COLLECTION,"TV","PRIVATE",Admission.INVITATION,true,EnumSet.allOf(Capability.class),1);
    when(membership.create(USER,"TV",Admission.INVITATION)).thenReturn(summary);
    when(membership.list(USER,null,20)).thenReturn(new Page<>(List.of(summary),null));
    when(membership.admission(COLLECTION,USER)).thenReturn(new AdmissionState(Admission.INVITATION,State.MEMBER));
    mvc.perform(post("/tv/collections").contentType(MediaType.APPLICATION_JSON)
      .content("{\"name\":\" TV \",\"admission\":\"INVITATION\"}"))
      .andExpect(status().isCreated()).andExpect(jsonPath("$.visibility").value("PRIVATE"));
    mvc.perform(get("/tv/collections")).andExpect(status().isOk()).andExpect(jsonPath("$.items[0].collection_id").value(COLLECTION.toString()))
      .andExpect(jsonPath("$.next_cursor").isEmpty());
    mvc.perform(get(BASE+"/admission")).andExpect(status().isOk()).andExpect(content().json("{\"admission\":\"INVITATION\",\"state\":\"MEMBER\"}",true));
    mvc.perform(post(BASE+"/invitations/email").contentType(MediaType.APPLICATION_JSON).content("{\"email\":\" Person@EXAMPLE.INVALID \"}"))
      .andExpect(status().isAccepted()).andExpect(content().string(""));
    verify(membership).inviteEmail(COLLECTION,USER,"person@example.invalid");
    mvc.perform(put(BASE+"/members/"+new UUID(0,9)+"/capabilities").contentType(MediaType.APPLICATION_JSON)
      .content("{\"capabilities\":[\"READ\",\"REVEAL_OWN_ENTRY\"]}")).andExpect(status().isNoContent());
    verify(membership).replaceCapabilities(COLLECTION,new UUID(0,9),USER,Set.of(Capability.READ,Capability.REVEAL_OWN_ENTRY));
  }
  @Test void hiddenEpisodeZeroAndNullPeerFieldsAreExact()throws Exception{
    String path=BASE+"/entries/"+ENTRY+"/episodes/"+EPISODE;
    when(content.episode(COLLECTION,ENTRY,EPISODE,USER)).thenReturn(new EpisodeDetail(EPISODE,1,null,null,false,0,true,null,null,null));
    when(content.reviews(COLLECTION,ENTRY,EPISODE,USER)).thenReturn(new Reviews(false,List.of()));
    when(content.rate(COLLECTION,ENTRY,EPISODE,USER,0)).thenReturn(new Rating(EPISODE,0));
    when(content.reveal(COLLECTION,ENTRY,EPISODE,USER)).thenReturn(new Disclosure(EPISODE,true));
    mvc.perform(get(path)).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
      .andExpect(content().json("{\"episode_id\":\""+EPISODE+"\",\"episode_number\":1,\"air_date\":null,\"runtime\":null,\"revealed\":false,\"own_score\":0,\"can_reveal\":true,\"review_count\":null,\"total_score\":null,\"average_rating\":null,\"own_comment\":null}",true));
    mvc.perform(get(path+"/reviews")).andExpect(status().isOk()).andExpect(content().json("{\"revealed\":false,\"reviews\":[]}",true));
    mvc.perform(put(path+"/rating/me").contentType(MediaType.APPLICATION_JSON).content("{\"score\":0}")).andExpect(status().isOk())
      .andExpect(jsonPath("$.score").value(0));
    mvc.perform(post(path+"/reveal")).andExpect(status().isOk()).andExpect(jsonPath("$.revealed").value(true));
    mvc.perform(put(path+"/rating/me").contentType(MediaType.APPLICATION_JSON).content("{\"score\":0.5}")).andExpect(status().isBadRequest());
    mvc.perform(post(path+"/reveal").content("{}")).andExpect(status().isBadRequest());
    verify(content,times(1)).rate(COLLECTION,ENTRY,EPISODE,USER,0);
    verify(content,times(1)).reveal(COLLECTION,ENTRY,EPISODE,USER);
  }
  @Test void attachAndSyncNeverUseProviderBeforeScopeAndRejectWrongIdentity()throws Exception{
    String attach=BASE+"/entries/tmdb";
    var existing=new Entry(ENTRY,SERIES,123,"TV",null,null,null,null);
    when(content.attachExisting(COLLECTION,USER,123)).thenThrow(new TvCollectionDeniedException()).thenReturn(Optional.of(existing),Optional.empty());
    mvc.perform(post(attach).contentType(MediaType.APPLICATION_JSON).content("{\"tmdb_id\":123}")).andExpect(status().isNotFound());
    verifyNoInteractions(provider);
    mvc.perform(post(attach).contentType(MediaType.APPLICATION_JSON).content("{\"tmdb_id\":123}")).andExpect(status().isOk())
      .andExpect(jsonPath("$.entry_id").value(ENTRY.toString()));
    verifyNoInteractions(provider);
    when(provider.series(123,"pt-BR")).thenReturn(new TvCatalog.SeriesDetails(new TvCatalog.Series(999,"Wrong",null,null,null,null),List.of()));
    mvc.perform(post(attach).contentType(MediaType.APPLICATION_JSON).content("{\"tmdb_id\":123}")).andExpect(status().isConflict());
    verify(content,never()).attachFetched(any(),any(),any(),any());
    String sync=BASE+"/entries/"+ENTRY+"/seasons/"+SEASON+"/sync";
    when(content.syncSource(COLLECTION,ENTRY,SEASON,USER)).thenReturn(new SeasonSource(SERIES,123,901,1));
    when(provider.season(123,1,"pt-BR")).thenReturn(new TvCatalog.SeasonDetails(902,1,List.of()));
    mvc.perform(post(sync)).andExpect(status().isConflict());
    verify(content,never()).sync(any(),any(),any(),any(),any(),any(),any());
  }
  @Test void legacyRatingOverloadsRetainTransactionMetadata() throws Exception {
    var attributes = new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource();
    var episode = com.moviemux.series.domain.repository.TvCollectionContent.class.getMethod("rate", UUID.class, UUID.class, UUID.class, UUID.class, int.class);
    var scope = com.moviemux.series.domain.repository.TvScopeRatings.class.getMethod("rate", com.moviemux.series.domain.repository.TvScopeRatings.Target.class, int.class);
    assertThat(attributes.getTransactionAttribute(episode,com.moviemux.series.adapter.repository.postgres.TvCollectionContentPostgresAdapter.class)).isNotNull();
    assertThat(attributes.getTransactionAttribute(scope,com.moviemux.series.adapter.repository.postgres.TvScopeRatingsPostgresAdapter.class)).isNotNull();
  }
}
