package com.krikbuzz.commentary;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Commentary storage. One row per (match_id, seq) thanks to the unique
 * constraint in the schema; writes are insert-if-absent so a duplicate is
 * ignored (upsert-safe) and never throws.
 */
@Repository
public class CommentaryRepository {

    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate transactionTemplate;

    public CommentaryRepository(JdbcTemplate jdbcTemplate, TransactionTemplate transactionTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.transactionTemplate = transactionTemplate;
    }

    /** Returns true when a new row was inserted, false when it already existed. */
    public boolean insertIfAbsent(String matchId, int seq, String text) {
        try {
            Boolean created = transactionTemplate.execute(status -> jdbcTemplate.update(
                    "insert into commentary (match_id, seq, text) values (?, ?, ?)",
                    matchId, seq, text) > 0);
            return Boolean.TRUE.equals(created);
        } catch (DataIntegrityViolationException ex) {
            // Unique (match_id, seq) already present. Upsert-safe no-op.
            return false;
        }
    }

    public Optional<String> findText(String matchId, int seq) {
        List<String> rows = jdbcTemplate.query(
                "select text from commentary where match_id = ? and seq = ?",
                (rs, rowNum) -> rs.getString(1),
                matchId, seq);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    /** All commentary texts for one match, keyed by ball seq. */
    public Map<Integer, String> findByMatchId(String matchId) {
        Map<Integer, String> bySeq = new HashMap<>();
        jdbcTemplate.query(
                "select seq, text from commentary where match_id = ?",
                rs -> {
                    bySeq.put(rs.getInt(1), rs.getString(2));
                },
                matchId);
        return bySeq;
    }
}
