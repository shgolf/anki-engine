package dev.shgolf.anki.repository;

import dev.shgolf.anki.domain.Card;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CardRepository extends JpaRepository<Card, UUID> {

    List<Card> findByArchivedFalse();

    @Query("SELECT c FROM Card c WHERE c.archived = false AND c.suspended = false")
    List<Card> findActive();

    @Query("SELECT c FROM Card c WHERE CAST(c.id AS string) LIKE :prefix% AND c.archived = false")
    List<Card> findByIdPrefix(@Param("prefix") String prefix);
}
