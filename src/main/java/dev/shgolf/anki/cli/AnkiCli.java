package dev.shgolf.anki.cli;

import dev.shgolf.anki.AnkiProperties;
import dev.shgolf.anki.domain.Card;
import dev.shgolf.anki.domain.ReviewLog;
import dev.shgolf.anki.domain.ReviewState;
import dev.shgolf.anki.repository.CardRepository;
import dev.shgolf.anki.repository.ReviewLogRepository;
import dev.shgolf.anki.repository.ReviewStateRepository;
import dev.shgolf.anki.service.ReviewService;
import dev.shgolf.anki.service.SyncService;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Component
public class AnkiCli implements ApplicationRunner {

    private static final ZoneId JST = ZoneId.of("Asia/Tokyo");

    private final AnkiProperties props;
    private final SyncService syncService;
    private final ReviewService reviewService;
    private final CardRepository cardRepo;
    private final ReviewStateRepository reviewStateRepo;
    private final ReviewLogRepository reviewLogRepo;

    public AnkiCli(AnkiProperties props, SyncService syncService, ReviewService reviewService,
                   CardRepository cardRepo, ReviewStateRepository reviewStateRepo, ReviewLogRepository reviewLogRepo) {
        this.props = props;
        this.syncService = syncService;
        this.reviewService = reviewService;
        this.cardRepo = cardRepo;
        this.reviewStateRepo = reviewStateRepo;
        this.reviewLogRepo = reviewLogRepo;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<String> nonOpts = args.getNonOptionArgs();
        if (nonOpts.isEmpty()) {
            printHelp();
            return;
        }

        String cmd = nonOpts.get(0);
        switch (cmd) {
            case "sync" -> runSync();
            case "today" -> {
                String deck = args.containsOption("deck") ? args.getOptionValues("deck").get(0) : null;
                runToday(deck);
            }
            case "review" -> {
                if (nonOpts.size() < 3) {
                    System.err.println("Usage: review <card-id-prefix> <grade>");
                    return;
                }
                runReview(nonOpts.get(1), nonOpts.get(2));
            }
            case "stats" -> runStats();
            default -> {
                System.err.println("Unknown command: " + cmd);
                printHelp();
            }
        }
    }

    private void runSync() {
        Path vault = Path.of(props.getVaultPath());
        System.out.println("Syncing vault: " + vault);
        SyncService.SyncSummary s = syncService.sync(vault);
        System.out.printf("新規: %d件 / 更新: %d件 / アーカイブ: %d件 / id付与: %d件 / 不正カード: %d件%n",
            s.inserted(), s.updated(), s.archived(), s.assignedIdFiles().size(), s.invalidFiles().size());
        if (!s.invalidFiles().isEmpty()) {
            System.out.println("不正カード一覧:");
            s.invalidFiles().forEach(f -> System.out.println("  " + f));
        }
        if (!s.assignedIdFiles().isEmpty()) {
            System.out.println("id を付与したファイル一覧(忘れずに git commit してください):");
            s.assignedIdFiles().forEach(f -> System.out.println("  " + f));
        }
    }

    private void runToday(String deck) {
        LocalDate today = LocalDate.now(JST);
        List<ReviewState> due = deck != null
            ? reviewStateRepo.findDueTodayByDeck(today, deck)
            : reviewStateRepo.findDueToday(today);

        if (due.isEmpty()) {
            System.out.println("今日の復習対象はありません。");
            return;
        }

        Map<UUID, Card> cards = new HashMap<>();
        cardRepo.findAllById(due.stream().map(ReviewState::getCardId).toList())
            .forEach(c -> cards.put(c.getId(), c));

        System.out.printf("%-8s  %-10s  %s%n", "ID", "デッキ", "質問");
        System.out.println("-".repeat(72));
        for (ReviewState rs : due) {
            Card card = cards.get(rs.getCardId());
            if (card == null) continue;
            String shortId = card.getId().toString().substring(0, 8);
            String q = card.getQuestion().replaceAll("\\s+", " ");
            if (q.length() > 60) q = q.substring(0, 60) + "...";
            System.out.printf("%-8s  %-10s  %s%n", shortId, card.getDeck(), q);
        }
        System.out.printf("%n合計: %d件%n", due.size());
    }

    private void runReview(String idPrefix, String gradeStr) {
        int grade;
        try {
            grade = Integer.parseInt(gradeStr);
        } catch (NumberFormatException e) {
            System.err.println("grade は 0-5 の整数を指定してください。");
            return;
        }

        List<Card> matches = cardRepo.findByIdPrefix(idPrefix);
        if (matches.isEmpty()) {
            System.err.println("カードが見つかりません: " + idPrefix);
            return;
        }
        if (matches.size() > 1) {
            System.err.println("IDが曖昧です。以下のいずれかを指定してください:");
            matches.forEach(c -> System.err.println("  " + c.getId()));
            return;
        }

        Card card = matches.get(0);
        try {
            ReviewState rs = reviewService.review(card.getId(), grade);
            System.out.printf("記録完了: grade=%d%n", grade);
            System.out.printf("次回復習日: %s (interval=%d日, EF=%.2f)%n",
                rs.getNextReviewDate(), rs.getIntervalDays(), rs.getEaseFactor());
        } catch (IllegalArgumentException e) {
            System.err.println("エラー: " + e.getMessage());
        }
    }

    private void runStats() {
        LocalDate today = LocalDate.now(JST);
        OffsetDateTime sevenDaysAgo = OffsetDateTime.now(JST).minusDays(7);

        Map<UUID, Card> cardById = new HashMap<>();
        cardRepo.findAll().forEach(c -> cardById.put(c.getId(), c));

        Map<String, List<Card>> byDeck = cardById.values().stream()
            .filter(c -> !c.isArchived())
            .collect(Collectors.groupingBy(Card::getDeck));

        Map<String, List<ReviewLog>> logsByDeck = new HashMap<>();
        for (ReviewLog log : reviewLogRepo.findSince(sevenDaysAgo)) {
            Card c = cardById.get(log.getCardId());
            if (c != null) logsByDeck.computeIfAbsent(c.getDeck(), k -> new ArrayList<>()).add(log);
        }

        // findDueToday already excludes archived cards, so the lookup never misses
        Map<String, Long> dueTodayByDeck = reviewStateRepo.findDueToday(today).stream()
            .collect(Collectors.groupingBy(
                rs -> cardById.get(rs.getCardId()).getDeck(),
                Collectors.counting()));

        System.out.printf("%-12s  %6s  %6s  %8s%n", "デッキ", "総数", "今日", "7日正答率");
        System.out.println("-".repeat(40));

        List<String> decks = new ArrayList<>(byDeck.keySet());
        Collections.sort(decks);
        for (String deck : decks) {
            int total = byDeck.get(deck).size();
            long dueCount = dueTodayByDeck.getOrDefault(deck, 0L);
            List<ReviewLog> logs = logsByDeck.getOrDefault(deck, List.of());
            String accuracy = logs.isEmpty() ? "-" :
                String.format("%.0f%%", logs.stream().filter(l -> l.getGrade() >= 3).count() * 100.0 / logs.size());
            System.out.printf("%-12s  %6d  %6d  %8s%n", deck, total, dueCount, accuracy);
        }
    }

    private void printHelp() {
        System.out.println("""
            anki-engine CLI

            コマンド:
              sync                    vault を同期する
              today [--deck <name>]   今日の復習対象を一覧表示
              review <id> <grade>     grade を記録して SM-2 を適用
              stats                   デッキ別の統計を表示

            grade の意味:
              5  完璧に即答
              4  正解、少し考えた
              3  正解、かなり苦労した
              2  不正解、答えを見れば思い出せた
              1  不正解、見覚えはある
              0  完全に忘れていた

            card-id は 8 桁の短縮形を受け付けます。
            """);
    }
}
