package com.moviemux.series;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import com.moviemux.series.adapter.repository.rest.KitTvCatalogProvider;
import com.moviemux.series.domain.exception.*;
import java.time.LocalDate;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class KitTvCatalogProviderTest {
  private MockRestServiceServer server;
  private KitTvCatalogProvider provider;
  @BeforeEach void setUp(){
    var b=RestClient.builder().baseUrl("http://127.0.0.1:1").defaultHeader("Authorization","Bearer synthetic");
    server=MockRestServiceServer.bindTo(b).build();provider=new KitTvCatalogProvider(b.build());
  }
  @AfterEach void verify(){server.verify();}

  @Test void searchEncodesTermAndPreservesTypedOptionalMetadata(){
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/search/tv?query=TV%20%26%20a%C3%A7%C3%A3o&page=2&language=pt-BR&include_adult=false"))
      .andExpect(header("Authorization","Bearer synthetic")).andRespond(withSuccess("""
        {"page":2,"total_pages":900,"results":[{"id":123,"name":"Série","original_name":"Series","poster_path":"/safe.jpg",
        "backdrop_path":null,"first_air_date":"2024-01-02","overview":"not returned","vote_average":9},
        {"id":124,"name":"Filtered","adult":true}]}
        """,MediaType.APPLICATION_JSON));
    var result=provider.search("TV & ação",2,"pt-BR");
    assertThat(result.page()).isEqualTo(2);assertThat(result.totalPages()).isEqualTo(500);
    assertThat(result.items()).singleElement().satisfies(item->{
      assertThat(item.tmdbId()).isEqualTo(123);assertThat(item.name()).isEqualTo("Série");
      assertThat(item.firstAirDate()).isEqualTo(LocalDate.of(2024,1,2));assertThat(item.backdropPath()).isNull();
    });
  }
  @Test void seriesAndSeasonKeepStableIdsAndSortNumbersWithoutSpoilers(){
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/tv/123?language=en-US")).andRespond(withSuccess("""
      {"id":123,"name":"TV","seasons":[{"id":901,"season_number":1,"episode_count":12,"name":"spoiler"},
      {"id":900,"season_number":0,"episode_count":null}],"last_episode_to_air":{"name":"spoiler"}}
      """,MediaType.APPLICATION_JSON));
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/tv/123/season/1?language=en-US")).andRespond(withSuccess("""
      {"id":901,"season_number":1,"episodes":[{"id":1002,"episode_number":2,"season_number":1,"show_id":123,
      "name":"spoiler","overview":"spoiler","still_path":"/spoiler.jpg","runtime":null,"air_date":""},
      {"id":1001,"episode_number":1,"season_number":1,"runtime":45,"air_date":"2024-01-02"}]}
      """,MediaType.APPLICATION_JSON));
    var s=provider.series(123,"en-US");assertThat(s.seasons()).extracting(x->x.tmdbId()).containsExactly(900L,901L);
    var season=provider.season(123,1,"en-US");assertThat(season.tmdbId()).isEqualTo(901);
    assertThat(season.episodes()).extracting(x->x.tmdbId()).containsExactly(1001L,1002L);
    assertThat(season.episodes().getLast().runtime()).isNull();
  }
  @Test void wrongParentMalformedIdentityPathAndUnavailableAreNotEmpty(){
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/tv/123/season/1?language=pt-BR")).andRespond(withSuccess(
      "{\"id\":901,\"season_number\":1,\"episodes\":[{\"id\":1001,\"episode_number\":1,\"show_id\":999}]}",MediaType.APPLICATION_JSON));
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/tv/123?language=pt-BR")).andRespond(withSuccess(
      "{\"id\":123,\"name\":\"TV\",\"poster_path\":\"https://wrong.example.invalid/a.jpg\",\"seasons\":[]}",MediaType.APPLICATION_JSON));
    server.expect(requestTo("http://127.0.0.1:1/api/v1/tmdb/tv/123?language=pt-BR")).andRespond(withResourceNotFound());
    assertThatThrownBy(()->provider.season(123,1,"pt-BR")).isInstanceOf(TvCatalogUnavailableException.class);
    assertThatThrownBy(()->provider.series(123,"pt-BR")).isInstanceOf(TvCatalogUnavailableException.class);
    assertThatThrownBy(()->provider.series(123,"pt-BR")).isInstanceOf(TvCatalogNotFoundException.class);
  }
}
