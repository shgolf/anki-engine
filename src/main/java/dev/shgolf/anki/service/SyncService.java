package dev.shgolf.anki.service;

import dev.shgolf.anki.domain.Card;
import dev.shgolf.anki.domain.ReviewState;
import dev.shgolf.anki.parser.ParsedCard;
import dev.shgolf.anki.parser.VaultScanner;
import dev.shgolf.anki.repository.CardRepository;
import dev.shgolf.anki.repository.ReviewStateRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;

@Service
public class SyncService {

    private static final Logger log = LoggerFactory.getLogger(SyncService.class);
    static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    private final VaultScanner scanner;
    private final CardRepository cardRepo;
    private final ReviewStateRepository reviewStateRepo;

    public SyncService(VaultScanner scanner, CardRepository cardRepo, ReviewStateRepository reviewStateRepo) {
        this.scanner = scanner;
        this.cardRepo = cardRepo;
        this.reviewStateRepo = reviewStateRepo;
    }

    public record SyncSummary(int inserted, int updated, int archived, List<String> assignedIdFiles, List<String> invalidFiles) {}

    @Transactional
    public SyncSummary sync(Path vaultRoot) {
        LocalDate today = LocalDate.now(JST);
        VaultScanner.ScanResult scan = scanner.scan(vaultRoot);

        Map<UUID, ParsedCard> vaultCards = new HashMap<>();
        for (ParsedCard pc : scan.cards()) {
            vaultCards.put(pc.id(), pc);
        }

        Map<UUID, Card> dbCards = new HashMap<>();
        for (Card c : cardRepo.findAll()) {
            dbCards.put(c.getId(), c);
        }

        int inserted = 0, updated = 0, archived = 0;

        // Insert or update
        for (ParsedCard pc : scan.cards()) {
            Card existing = dbCards.get(pc.id());
            if (existing == null) {
                Card card = new Card(pc.id(), pc.deck(), pc.filePath(),
                    pc.question(), pc.answer(), pc.tags().toArray(new String[0]), pc.suspended());
                cardRepo.save(card);
                ReviewState rs = new ReviewState(pc.id(), today);
                reviewStateRepo.save(rs);
                inserted++;
            } else {
                boolean changed = !Objects.equals(existing.getQuestion(), pc.question())
                    || !Objects.equals(existing.getAnswer(), pc.answer())
                    || !Arrays.equals(existing.getTags(), pc.tags().toArray(new String[0]))
                    || !Objects.equals(existing.getDeck(), pc.deck())
                    || !Objects.equals(existing.getFilePath(), pc.filePath())
                    || existing.isSuspended() != pc.suspended()
                    || existing.isArchived();
                if (changed) {
                    existing.setDeck(pc.deck());
                    existing.setFilePath(pc.filePath());
                    existing.setQuestion(pc.question());
                    existing.setAnswer(pc.answer());
                    existing.setTags(pc.tags().toArray(new String[0]));
                    existing.setSuspended(pc.suspended());
                    existing.setArchived(false);
                    cardRepo.save(existing);
                    updated++;
                }
            }
        }

        // Archive cards no longer in vault
        for (Card c : dbCards.values()) {
            if (!vaultCards.containsKey(c.getId()) && !c.isArchived()) {
                c.setArchived(true);
                cardRepo.save(c);
                archived++;
            }
        }

        return new SyncSummary(inserted, updated, archived, scan.assignedIdFiles(), scan.invalidFiles());
    }
}
