package com.krikbuzz.prediction;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface PredictionRepository extends JpaRepository<Prediction, Long> {

    List<Prediction> findByMatchIdAndPointsIsNull(String matchId);

    List<Prediction> findByMatchIdAndUserIdOrderByInningsAscOverNumberAsc(
            String matchId, Long userId);

    @Query("select distinct p.matchId from Prediction p where p.points is null")
    List<String> findMatchIdsWithUnscored();

    /**
     * Sets points only where they are still NULL, so a prediction is scored
     * at most once even if the scorer runs twice at the same time.
     */
    @Modifying(flushAutomatically = true)
    @Query("update Prediction p set p.points = :points"
            + " where p.matchId = :matchId and p.innings = :innings"
            + " and p.overNumber = :overNumber and p.bucket = :bucket"
            + " and p.points is null")
    int scoreBucket(
            @Param("matchId") String matchId,
            @Param("innings") int innings,
            @Param("overNumber") int overNumber,
            @Param("bucket") String bucket,
            @Param("points") int points);

    /** Removes unscored predictions that belong to innings deleted by retention. */
    @Modifying(clearAutomatically = true)
    @Query("delete from Prediction p where p.matchId = :matchId"
            + " and p.innings < :innings and p.points is null")
    int deleteUnscoredInningsBefore(
            @Param("matchId") String matchId, @Param("innings") int innings);

    @Query("select new com.krikbuzz.prediction.LeaderboardRow("
            + " p.userId, u.name, sum(p.points), count(p),"
            + " sum(case when p.points = 10 then 1L else 0L end))"
            + " from Prediction p, User u"
            + " where u.id = p.userId and p.matchId = :matchId and p.points is not null"
            + " group by p.userId, u.name")
    List<LeaderboardRow> findLeaderboardRows(@Param("matchId") String matchId);
}
