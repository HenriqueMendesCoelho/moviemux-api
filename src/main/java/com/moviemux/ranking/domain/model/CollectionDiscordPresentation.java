package com.moviemux.ranking.domain.model;

import com.moviemux.ranking.domain.exception.CollectionIntegrationException;
import java.util.regex.Pattern;

/** Optional, non-credential settings. Null clears a value. */
public record CollectionDiscordPresentation(String roleId, String botName) {
  private static final Pattern ROLE = Pattern.compile("[0-9]{17,20}");

  public CollectionDiscordPresentation {
    if ((roleId != null && !validRoleId(roleId)) || (botName != null && !validBotName(botName)))
      throw new CollectionIntegrationException(CollectionIntegrationException.Reason.INVALID_PRESENTATION);
  }

  public static boolean validRoleId(String roleId) {
    return roleId != null && ROLE.matcher(roleId).matches();
  }

  public static boolean validBotName(String botName) {
    return botName != null && !botName.isBlank() && botName.codePointCount(0,botName.length()) <= 80
        && botName.codePoints().noneMatch(cp -> Character.isISOControl(cp)
            || Character.getType(cp) == Character.SURROGATE);
  }
}
