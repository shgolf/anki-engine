package dev.shgolf.anki.parser;

import java.util.List;
import java.util.UUID;

public record ParsedCard(
    UUID id,
    String deck,
    String filePath,
    String question,
    String answer,
    List<String> tags,
    boolean suspended,
    boolean idWasAssigned
) {}
