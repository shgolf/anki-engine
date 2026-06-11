package dev.shgolf.anki.parser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.List;

@Component
public class VaultScanner {

    private static final Logger log = LoggerFactory.getLogger(VaultScanner.class);
    private final CardParser parser = new CardParser();

    public record ScanResult(List<ParsedCard> cards, List<String> invalidFiles, int assignedIdCount) {}

    /**
     * Scans <vaultRoot>/anki/ and returns parsed cards.
     * anki/<deck>/<card>.md  → deck = folder name
     * anki/<card>.md         → deck = "default"
     */
    public ScanResult scan(Path vaultRoot) {
        Path ankiDir = vaultRoot.resolve("anki");
        if (!Files.isDirectory(ankiDir)) {
            log.warn("anki/ directory not found under {}", vaultRoot);
            return new ScanResult(List.of(), List.of(), 0);
        }

        List<ParsedCard> cards = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        int assignedCount = 0;

        try (var stream = Files.walk(ankiDir, 2)) {
            List<Path> mdFiles = stream
                .filter(p -> !Files.isDirectory(p))
                .filter(p -> p.toString().endsWith(".md"))
                .toList();

            for (Path file : mdFiles) {
                Path rel = ankiDir.relativize(file);
                String deck;
                String vaultRelative = vaultRoot.relativize(file).toString();

                if (rel.getNameCount() == 1) {
                    deck = "default";
                } else if (rel.getNameCount() == 2) {
                    deck = rel.getName(0).toString();
                } else {
                    log.warn("Skipping deeply nested file (max 2 levels): {}", file);
                    continue;
                }

                var result = parser.parse(file, deck, vaultRelative);
                if (result.isPresent()) {
                    if (result.get().idWasAssigned()) assignedCount++;
                    cards.add(result.get());
                } else {
                    invalid.add(vaultRelative);
                }
            }
        } catch (IOException e) {
            log.error("Failed to scan vault: {}", e.getMessage());
        }

        return new ScanResult(cards, invalid, assignedCount);
    }
}
