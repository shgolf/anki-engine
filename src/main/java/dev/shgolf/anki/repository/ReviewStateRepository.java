package dev.shgolf.anki.repository;

import dev.shgolf.anki.domain.ReviewState;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface ReviewStateRepository extends JpaRepository<ReviewState, UUID> {

    @Query("""
        SELECT rs FROM ReviewState rs
        JOIN Card c ON c.id = rs.cardId
        WHERE rs.nextReviewDate <= :today
          AND c.suspended = false
          AND c.archived = false
        """)
    List<ReviewState> findDueToday(@Param("today") LocalDate today);

    @Query("""
        SELECT rs FROM ReviewState rs
        JOIN Card c ON c.id = rs.cardId
        WHERE rs.nextReviewDate <= :today
          AND c.suspended = false
          AND c.archived = false
          AND c.deck = :deck
        """)
    List<ReviewState> findDueTodayByDeck(@Param("today") LocalDate today, @Param("deck") String deck);
}
