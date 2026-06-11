package dev.shgolf.anki.service;

import dev.shgolf.anki.repository.CardRepository;
import dev.shgolf.anki.repository.ReviewStateRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.*;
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

    private Path vaultFixture() throws URISyntaxException {
        return Path.of(getClass().getClassLoader().getResource("vault-fixture").toURI());
    }

    @Test
    void firstSync_insertsAllValidCards() throws Exception {
        Path vault = vaultFixture();
        SyncService.SyncSummary summary = syncService.sync(vault);

        // vault-fixture has: regression-ols-blue, suspended-card, verbs-of-motion (valid)
        // no-id-card has no id → assigned and inserted
        // missing-answer is invalid → skipped
        assertThat(summary.inserted()).isGreaterThanOrEqualTo(3);
        assertThat(summary.invalidFiles()).anyMatch(f -> f.contains("missing-answer"));
        assertThat(summary.updated()).isEqualTo(0);
        assertThat(summary.archived()).isEqualTo(0);
    }

    @Test
    void secondSync_isIdempotent() throws Exception {
        Path vault = vaultFixture();
        syncService.sync(vault);
        SyncService.SyncSummary second = syncService.sync(vault);

        assertThat(second.inserted()).isEqualTo(0);
        assertThat(second.updated()).isEqualTo(0);
        assertThat(second.archived()).isEqualTo(0);
    }

    @Test
    void archiveAndUnarchive(@TempDir Path tmpVault) throws Exception {
        // Set up a temporary vault with one card
        Path ankiDir = tmpVault.resolve("anki/deck");
        Files.createDirectories(ankiDir);

        UUID cardId = UUID.fromString("feedface-0000-0000-0000-000000000001");
        Path cardFile = ankiDir.resolve("card.md");
        Files.writeString(cardFile, """
            ---
            id: %s
            ---

            ## Q

            アーカイブテスト

            ## A

            削除→archived、復活→unarchived
            """.formatted(cardId));

        // First sync: insert
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId)).isPresent();
        assertThat(cardRepo.findById(cardId).get().isArchived()).isFalse();

        // Delete file: sync again → archived
        Files.delete(cardFile);
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId).get().isArchived()).isTrue();
        // Archived card should not appear in review states lookup (but row still exists)
        assertThat(reviewStateRepo.findDueToday(
            java.time.LocalDate.now(SyncService.JST))).noneMatch(rs -> rs.getCardId().equals(cardId));

        // Restore file: sync again → unarchived
        Files.writeString(cardFile, """
            ---
            id: %s
            ---

            ## Q

            アーカイブテスト

            ## A

            削除→archived、復活→unarchived
            """.formatted(cardId));
        syncService.sync(tmpVault);
        assertThat(cardRepo.findById(cardId).get().isArchived()).isFalse();
    }
}
