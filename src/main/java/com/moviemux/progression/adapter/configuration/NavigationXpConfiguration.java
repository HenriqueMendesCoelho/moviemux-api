package com.moviemux.progression.adapter.configuration;

import com.moviemux.progression.domain.model.NavigationXpPolicy;
import java.math.BigDecimal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class NavigationXpConfiguration {
  @Bean
  NavigationXpPolicy navigationXpPolicy(
      @Value("${moviemux.navigation-xp.daily-cap:100}") int cap,
      @Value("${moviemux.navigation-xp.multiplier:1}") BigDecimal multiplier) {
    return new NavigationXpPolicy(cap, multiplier);
  }
}
