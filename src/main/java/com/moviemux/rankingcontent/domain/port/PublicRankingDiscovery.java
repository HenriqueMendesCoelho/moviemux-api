package com.moviemux.rankingcontent.domain.port;
import com.moviemux.rankingcontent.domain.model.PublicRankingSummary;
import java.util.List;
import java.util.UUID;

public interface PublicRankingDiscovery {
  List<PublicRankingSummary> browse(UUID after,int maxRows,String query);
}
