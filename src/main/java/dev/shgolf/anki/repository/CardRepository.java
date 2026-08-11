package dev.shgolf.anki.repository;

import dev.shgolf.anki.domain.Card;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface CardRepository extends JpaRepository<Card, UUID> {

    @Query(value = "SELECT * FROM cards WHERE CAST(id AS text) LIKE :prefix || '%' AND archived = false", nativeQuery = true)
    List<Card> findByIdPrefix(@Param("prefix") String prefix);
}
