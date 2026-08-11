package dev.shgolf.anki.parser;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses a single Markdown card file. No Spring dependencies — pure file I/O.
 */
public class CardParser {

    private static final Logger log = LoggerFactory.getLogger(CardParser.class);
    private static final Pattern FRONTMATTER = Pattern.compile("^---\\r?\\n(.*?)\\r?\\n---\\r?\\n?(.*)", Pattern.DOTALL);
    private static final Pattern Q_SECTION = Pattern.compile("(?m)^## Q\\s*$");
    private static final Pattern A_SECTION = Pattern.compile("(?m)^## A\\s*$");

    // SafeConstructor prevents arbitrary Java object instantiation via YAML tags (e.g. !!java.lang.Runtime)
    private final Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));

    /**
     * Parses the given file as a card. Returns empty on invalid card (logs warning).
     * If id is missing, writes it to the file as a side effect.
     */
    public Optional<ParsedCard> parse(Path file, String deck, String vaultRelativePath) {
        String raw;
        try {
            raw = Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("Cannot read file {}: {}", file, e.getMessage());
            return Optional.empty();
        }

        Matcher fm = FRONTMATTER.matcher(raw);
        if (!fm.matches()) {
            log.warn("No valid frontmatter in {}", file);
            return Optional.empty();
        }

        String frontmatterYaml = fm.group(1);
        String body = fm.group(2);

        Map<String, Object> meta;
        try {
            meta = yaml.load(frontmatterYaml);
            if (meta == null) meta = Map.of();
        } catch (Exception e) {
            log.warn("Broken frontmatter YAML in {}: {}", file, e.getMessage());
            return Optional.empty();
        }

        Optional<String[]> qa = extractQA(body, file);
        if (qa.isEmpty()) return Optional.empty();
        String question = qa.get()[0];
        String answer = qa.get()[1];

        boolean idWasAssigned = false;
        UUID id;
        Object rawId = meta.get("id");
        if (rawId == null || rawId.toString().isBlank()) {
            id = UUID.randomUUID();
            // If the id cannot be persisted to the file, skip the card entirely:
            // inserting it anyway would generate a different UUID (= duplicate card) on the next sync
            if (!writeIdToFile(file, raw, id)) {
                return Optional.empty();
            }
            idWasAssigned = true;
        } else {
            try {
                id = UUID.fromString(rawId.toString().trim());
            } catch (IllegalArgumentException e) {
                log.warn("Invalid UUID '{}' in {}", rawId, file);
                return Optional.empty();
            }
        }

        List<String> tags = extractTags(meta);
        boolean suspended = Boolean.TRUE.equals(meta.get("suspend"));

        return Optional.of(new ParsedCard(id, deck, vaultRelativePath, question, answer, tags, suspended, idWasAssigned));
    }

    private Optional<String[]> extractQA(String body, Path file) {
        Matcher qm = Q_SECTION.matcher(body);
        Matcher am = A_SECTION.matcher(body);

        if (!qm.find()) {
            log.warn("No '## Q' section in {}", file);
            return Optional.empty();
        }
        int qEnd = qm.end();

        if (!am.find()) {
            log.warn("No '## A' section in {}", file);
            return Optional.empty();
        }
        int aStart = am.start();
        int aEnd = am.end();

        if (aStart < qEnd) {
            log.warn("'## A' appears before '## Q' in {}", file);
            return Optional.empty();
        }

        String question = body.substring(qEnd, aStart).strip();
        String answer = body.substring(aEnd).strip();

        if (question.isEmpty()) {
            log.warn("Empty question body in {}", file);
            return Optional.empty();
        }
        if (answer.isEmpty()) {
            log.warn("Empty answer body in {}", file);
            return Optional.empty();
        }

        return Optional.of(new String[]{question, answer});
    }

    @SuppressWarnings("unchecked")
    private List<String> extractTags(Map<String, Object> meta) {
        Object rawTags = meta.get("tags");
        if (rawTags instanceof List<?> list) {
            return list.stream().map(Object::toString).toList();
        }
        return List.of();
    }

    private boolean writeIdToFile(Path file, String originalContent, UUID id) {
        // Insert "id: <uuid>" as the first line inside the frontmatter block,
        // preserving the file's existing line ending style (DESIGN 2.5)
        String newline = originalContent.contains("\r\n") ? "\r\n" : "\n";
        String updated = originalContent.replaceFirst(
            "\\A---\\R",
            Matcher.quoteReplacement("---" + newline + "id: " + id + newline)
        );
        try {
            Files.writeString(file, updated, StandardCharsets.UTF_8);
            log.info("Assigned id {} to {}", id, file);
            return true;
        } catch (IOException e) {
            log.warn("Cannot write id to {}, skipping card: {}", file, e.getMessage());
            return false;
        }
    }
}
