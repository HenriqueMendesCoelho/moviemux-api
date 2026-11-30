package com.moviemux.user.adapter.controller.mapper;

import com.moviemux.user.adapter.controller.dto.UserResponseAdmDto;
import com.moviemux.user.adapter.controller.dto.UserResponseDto;
import com.moviemux.user.domain.model.User;
import com.moviemux.progression.domain.repository.AdminVisibleBadges;
import java.util.List;
import com.moviemux.user.domain.repository.UserActivityReader;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class UserResponseMapper {
  private final UserActivityReader activityReader;
  private final AdminVisibleBadges badges;

  public UserResponseDto toResponse(User user) {
    enrich(user);
    return new UserResponseDto(user);
  }

  public UserResponseAdmDto toAdminResponse(User user) {
    return toAdminResponses(List.of(user)).getFirst();
  }

  public List<UserResponseAdmDto> toAdminResponses(List<User> users) {
    var projected=badges.read(users.stream().map(User::getId).toList());
    return users.stream().map(user->{
      enrich(user);
      var response=new UserResponseAdmDto(user);
      response.setProgressionBadge(projected.get(user.getId()));
      return response;
    }).toList();
  }

  private void enrich(User user) {
    var activity = activityReader.read(user.getId());
    var statistics = user.getStatistics();
    statistics.setRatingsGiven(activity.ratingsGiven());
    statistics.setRegisteredMovies(activity.registeredMovies());
    statistics.setDisplayTime(activity.displayTime());
    statistics.setAverageRatingMovies(activity.averageRatingMovies());
  }
}
