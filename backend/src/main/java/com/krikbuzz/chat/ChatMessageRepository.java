package com.krikbuzz.chat;

import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ChatMessageRepository extends JpaRepository<ChatMessage, Long> {

    /** Newest first; callers reverse the list to get oldest first. */
    List<ChatMessage> findByMatchIdOrderByIdDesc(String matchId, Pageable pageable);

    @Query("select distinct c.matchId from ChatMessage c")
    List<String> findMatchIdsWithMessages();

    @Modifying(clearAutomatically = true)
    @Query("delete from ChatMessage c where c.matchId = :matchId and c.id < :id")
    int deleteByMatchIdAndIdBefore(@Param("matchId") String matchId, @Param("id") long id);
}
