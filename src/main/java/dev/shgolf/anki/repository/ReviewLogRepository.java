package dev.shgolf.anki.repository;

import dev.shgolf.anki.domain.ReviewLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface ReviewLogRepository extends JpaRepository<ReviewLog, Long> {

    List<ReviewLog> findByCardId(UUID cardId);

    @Query("""
        SELECT rl FROM ReviewLog rl
        JOIN Card c ON c.id = rl.cardId
        WHERE rl.reviewedAt >= :since AND c.deck = :deck
        ORDER BY rl.reviewedAt DESC
        """)
    List<ReviewLog> findByDeckSince(@Param("deck") String deck, @Param("since") OffsetDateTime since);

    @Query("""
        SELECT rl FROM ReviewLog rl
        WHERE rl.reviewedAt >= :since
        ORDER BY rl.reviewedAt DESC
        """)
    List<ReviewLog> findSince(@Param("since") OffsetDateTime since);
}
