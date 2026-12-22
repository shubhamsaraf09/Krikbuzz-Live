package com.krikbuzz.feed;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int since);

    List<Ball> findByMatchIdAndInningsOrderBySeqAsc(String matchId, int innings);

    Optional<Ball> findTopByMatchIdOrderBySeqDesc(String matchId);

    List<Ball> findTop1000ByMatchIdOrderBySeqDesc(String matchId);

    @Query("select coalesce(max(b.seq), 0) from Ball b where b.matchId = :matchId")
    int findMaxSeq(@Param("matchId") String matchId);

    @Query("select distinct b.matchId from Ball b")
    List<String> findMatchIdsWithBalls();

    @Query("select coalesce(max(b.innings), 0) from Ball b where b.matchId = :matchId")
    int findMaxInnings(@Param("matchId") String matchId);

    @Query("select coalesce(min(b.seq), 0) from Ball b where b.matchId = :matchId")
    int findMinSeq(@Param("matchId") String matchId);

    @Modifying(clearAutomatically = true)
    @Query("delete from Ball b where b.matchId = :matchId and b.innings < :innings")
    int deleteInningsBefore(@Param("matchId") String matchId, @Param("innings") int innings);

    @Modifying(clearAutomatically = true)
    @Query(value = "delete from commentary where match_id = :matchId and seq < :seq", nativeQuery = true)
    int deleteCommentaryBeforeSeq(@Param("matchId") String matchId, @Param("seq") int seq);
}
