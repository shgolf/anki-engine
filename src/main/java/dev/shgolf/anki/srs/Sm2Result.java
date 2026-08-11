package dev.shgolf.anki.srs;

import java.math.BigDecimal;
import java.time.LocalDate;

public record Sm2Result(
    int repetition,
    int intervalDays,
    BigDecimal easeFactor,
    LocalDate nextReviewDate
) {}
