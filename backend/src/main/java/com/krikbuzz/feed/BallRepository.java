package com.krikbuzz.feed;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BallRepository extends JpaRepository<Ball, Long> {

    List<Ball> findByMatchIdAndSeqGreaterThanOrderBySeqAsc(String matchId, int since);

    List<Ball> findByMatchIdAndInningsOrderBySeqAsc(String matchId, int innings);

    Optional<Ball> findTopByMatchIdOrderBySeqDesc(String matchId);

    @Query("select coalesce(max(b.seq), 0) from Ball b where b.matchId = :matchId")
    int findMaxSeq(@Param("matchId") String matchId);
}
