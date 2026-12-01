package com.moviemux.user.adapter.controller.mapper;

import com.moviemux.user.adapter.controller.dto.UserResponseAdmDto;
import com.moviemux.user.adapter.controller.dto.UserResponseDto;
import com.moviemux.user.domain.model.User;
import com.moviemux.progression.domain.repository.AdminVisibleBadges;
import java.util.List;
import com.moviemux.user.domain.repository.UserActivityReader;
import com.moviemux.user.adapter.repository.postgres.UserAvatarProjection;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

@Component
public class UserResponseMapper {
  private final UserActivityReader activityReader;
  private final AdminVisibleBadges badges;
  private final UserAvatarProjection avatars;

  @Autowired
  public UserResponseMapper(UserActivityReader activityReader,AdminVisibleBadges badges,UserAvatarProjection avatars) {
    this.activityReader=activityReader;this.badges=badges;this.avatars=avatars;
  }

  public UserResponseMapper(UserActivityReader activityReader,AdminVisibleBadges badges) {
    this(activityReader,badges,null);
  }

  public UserResponseDto toResponse(User user) {
    enrich(user);
    var response=new UserResponseDto(user);
    if(avatars!=null)response.setAvatarUrl(avatars.read(List.of(user.getId()),false).get(user.getId()));
    return response;
  }

  public UserResponseAdmDto toAdminResponse(User user) {
    return toAdminResponses(List.of(user)).getFirst();
  }

  public List<UserResponseAdmDto> toAdminResponses(List<User> users) {
    var ids=users.stream().map(User::getId).toList();
    var projected=badges.read(ids);
    var photos=avatars==null?java.util.Map.<java.util.UUID,String>of():avatars.read(ids,true);
    return users.stream().map(user->{
      enrich(user);
      var response=new UserResponseAdmDto(user);
      response.setProgressionBadge(projected.get(user.getId()));
      response.setAvatarUrl(photos.get(user.getId()));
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
