package com.moviemux.series;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.moviemux.series.adapter.controller.TvCatalogController;
import com.moviemux.series.domain.model.TvCatalog;
import com.moviemux.series.domain.repository.TvCatalogProvider;
import com.moviemux.series.domain.exception.*;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TvCatalogControllerTest {
  private final TvCatalogProvider provider=mock(TvCatalogProvider.class);
  private MockMvc mvc;
  private static final String BASE="/tv/catalog";
  public static class Principal extends User {
    private final UUID userid=UUID.randomUUID();
    public Principal(){super("synthetic","unused",true,true,true,true,List.of());}
    public UUID getUserid(){return userid;}
  }
  @BeforeEach void setup(){
    var mapper=new ObjectMapper().registerModule(new JavaTimeModule()).setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);
    mvc=MockMvcBuilders.standaloneSetup(new TvCatalogController(provider))
      .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver())
      .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper)).build();
    SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(new Principal(),null,"ROLE_USER"));
  }
  @AfterEach void cleanup(){SecurityContextHolder.clearContext();}
  @Test void exactReadDtosAreTypedAndSpoilerMinimal() throws Exception {
    var series=new TvCatalog.Series(123,"Synthetic TV",null,"/safe.jpg",null,null);
    when(provider.search("TV",1,"pt-BR")).thenReturn(new TvCatalog.SearchPage(1,1,List.of(series)));
    when(provider.series(123,"en-US")).thenReturn(new TvCatalog.SeriesDetails(series,List.of(new TvCatalog.Season(901,1,2))));
    when(provider.season(123,1,"pt-BR")).thenReturn(new TvCatalog.SeasonDetails(901,1,List.of(new TvCatalog.Episode(1001,1,null,null))));
    mvc.perform(get(BASE+"/search").param("query"," TV ")).andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
      .andExpect(content().json("{\"page\":1,\"total_pages\":1,\"items\":[{\"tmdb_id\":123,\"name\":\"Synthetic TV\",\"original_name\":null,\"poster_path\":\"/safe.jpg\",\"backdrop_path\":null,\"first_air_date\":null}]}",true));
    mvc.perform(get(BASE+"/123").param("language","en-US")).andExpect(status().isOk()).andExpect(jsonPath("$.tmdb_id").value(123))
      .andExpect(jsonPath("$.seasons[0].season_number").value(1)).andExpect(jsonPath("$.last_episode_to_air").doesNotExist());
    mvc.perform(get(BASE+"/123/seasons/1")).andExpect(status().isOk()).andExpect(content().json(
      "{\"tmdb_id\":901,\"season_number\":1,\"episodes\":[{\"tmdb_id\":1001,\"episode_number\":1,\"air_date\":null,\"runtime\":null}]}",true));
  }
  @Test void malformedOrDeniedNeverCallsProviderAndErrorsRedact() throws Exception {
    mvc.perform(get(BASE+"/search").param("query","TV").param("page","501")).andExpect(status().isBadRequest());
    mvc.perform(get(BASE+"/search").param("query","TV","other")).andExpect(status().isBadRequest());
    mvc.perform(get(BASE+"/123").param("language","bad")).andExpect(status().isBadRequest());
    mvc.perform(get(BASE+"/-1")).andExpect(status().isBadRequest());
    verifyNoInteractions(provider);
    when(provider.series(123,"pt-BR")).thenThrow(new TvCatalogUnavailableException(),new TvCatalogNotFoundException());
    mvc.perform(get(BASE+"/123")).andExpect(status().isBadGateway()).andExpect(content().json("{\"code\":\"tv.catalog_unavailable\"}",true));
    mvc.perform(get(BASE+"/123")).andExpect(status().isNotFound()).andExpect(content().json("{\"code\":\"catalog.not_found\"}",true));
    SecurityContextHolder.clearContext();mvc.perform(get(BASE+"/123")).andExpect(status().isNotFound());
    verify(provider,times(2)).series(123,"pt-BR");
  }
}
