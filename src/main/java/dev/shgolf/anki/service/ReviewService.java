package dev.shgolf.anki.service;

import dev.shgolf.anki.domain.ReviewLog;
import dev.shgolf.anki.domain.ReviewState;
import dev.shgolf.anki.repository.CardRepository;
import dev.shgolf.anki.repository.ReviewLogRepository;
import dev.shgolf.anki.repository.ReviewStateRepository;
import dev.shgolf.anki.srs.Sm2Algorithm;
import dev.shgolf.anki.srs.Sm2Result;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

@Service
public class ReviewService {

    static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    private final ReviewStateRepository reviewStateRepo;
    private final ReviewLogRepository reviewLogRepo;
    private final CardRepository cardRepo;

    public ReviewService(ReviewStateRepository reviewStateRepo, ReviewLogRepository reviewLogRepo, CardRepository cardRepo) {
        this.reviewStateRepo = reviewStateRepo;
        this.reviewLogRepo = reviewLogRepo;
        this.cardRepo = cardRepo;
    }

    /**
     * Records a review grade for a card and applies SM-2. Returns the updated ReviewState.
     */
    @Transactional
    public ReviewState review(UUID cardId, int grade) {
        if (grade < 0 || grade > 5) throw new IllegalArgumentException("grade must be 0-5");

        ReviewState rs = reviewStateRepo.findById(cardId)
            .orElseThrow(() -> new IllegalArgumentException("No review state for card: " + cardId));

        LocalDate today = LocalDate.now(JST);
        Sm2Result result = Sm2Algorithm.calculate(
            rs.getRepetition(), rs.getIntervalDays(), rs.getEaseFactor(), grade, today);

        rs.setRepetition(result.repetition());
        rs.setIntervalDays(result.intervalDays());
        rs.setEaseFactor(result.easeFactor());
        rs.setNextReviewDate(result.nextReviewDate());
        reviewStateRepo.save(rs);

        ReviewLog log = new ReviewLog(cardId, grade, result.intervalDays(), result.easeFactor(), result.nextReviewDate());
        reviewLogRepo.save(log);

        return rs;
    }
}
