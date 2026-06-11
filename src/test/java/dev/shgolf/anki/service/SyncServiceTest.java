package dev.shgolf.anki.service;

import dev.shgolf.anki.domain.Card;
import dev.shgolf.anki.repository.CardRepository;
import dev.shgolf.anki.repository.ReviewLogRepository;
import dev.shgolf.anki.repository.ReviewStateRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
class SyncServiceTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
        .withDatabaseName("anki")
        .withUsername("anki")
        .withPassword("anki");

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
    }

    @Autowired SyncService syncService;
    @Autowired CardRepository cardRepo;
    @Autowired ReviewStateRepository reviewStateRepo;
    @Autowired ReviewLogRepository reviewLogRepo;

    @BeforeEach
    void cleanDatabase() {
        reviewLogRepo.deleteAll();
        reviewStateRepo.deleteAll();
        cardRepo.deleteAll();
    }

    /**
     * Copies the classpath vault fixture into a temp dir so that the id auto-assign
     * side effect (file rewrite) never mutates the shared classpath copy.
     */
    private Path copyFixture(Path target) throws Exception {
        Path src = Path.of(getClass().getClassLoader().getResource("vault-fixture").toURI());
        try (var stream = Files.walk(src)) {
            for (Path p : stream.toList()) {
                Path dest = target.resolve(src.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(p, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        return target;
    }

    @Test
    void firstSync_insertsAllValidCards(@TempDir Path tmp) throws Exception {
        Path vault = copyFixture(tmp);
        SyncService.SyncSummary summary = syncService.sync(vault);

        // regression-ols-blue, suspended-card, verbs-of-motion + no-id-card (id assigned) = 4
        assertThat(summary.inserted()).isEqualTo(4);
        assertThat(summary.assignedIdFiles()).singleElement().asString().contains("no-id-card");
        assertThat(summary.invalidFiles()).singleElement().asString().contains("missing-answer");
        assertThat(summary.updated()).isZero();
        assertThat(summary.archived()).isZero();
    }

    @Test
    void secondSync_isIdempotent(@TempDir Path tmp) throws Exception {
        Path vault = copyFixture(tmp);
        syncService.sync(vault);
        SyncService.SyncSummary second = syncService.sync(vault);

        assertThat(second.inserted()).isZero();
        assertThat(second.updated()).isZero();
        assertThat(second.archived()).isZero();
        // the id assigned on the first sync was persisted to the file, so none on the second
        assertThat(second.assignedIdFiles()).isEmpty();
    }

    @Test
    void findByIdPrefix_resolvesShortId(@TempDir Path tmp) throws Exception {
        syncService.sync(copyFixture(tmp));

        List<Card> matches = cardRepo.findByIdPrefix("8f3a2c1e");
        assertThat(matches).hasSize(1);
        assertThat(matches.get(0).getId())
            .isEqualTo(UUID.fromString("8f3a2c1e-9b4d-4e6f-a1b2-c3d4e5f6a7b8"));

        assertThat(cardRepo.findByIdPrefix("ffffffff")).isEmpty();
    }

    @Test
    void archiveAndUnarchive(@TempDir Path tmpVault) throws Exception {
        Path ankiDir = tmpVault.resolve("anki/deck");
        Files.createDirectories(ankiDir);

        UUID cardId = UUID.fromString("feedface-0000-0000-0000-000000000001");
        Path cardFile = ankiDir.resolve("card.md");
        String content = """
            ---
            id: %s
            ---

            ## Q

            アーカイブテスト

            ## A

            削除→archived、復活→unarchived
            """.formatted(cardId);
        Files.writeString(cardFile, content);

        // First sync: insert
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId)).isPresent();
        assertThat(cardRepo.findById(cardId).get().isArchived()).isFalse();

        // Delete file: sync again → archived
        Files.delete(cardFile);
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId).get().isArchived()).isTrue();
        // Archived card must not appear as due (but the row still exists)
        assertThat(reviewStateRepo.findDueToday(LocalDate.now(SyncService.JST)))
            .noneMatch(rs -> rs.getCardId().equals(cardId));

        // Restore file: sync again → unarchived
        Files.writeString(cardFile, content);
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId).get().isArchived()).isFalse();
    }
}
