package dev.shgolf.anki.srs;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;

/**
 * Pure SM-2 implementation. No I/O dependencies — safe to unit test without Spring.
 * EF' = EF + (0.1 - (5-grade) * (0.08 + (5-grade) * 0.02)), floor at 1.3.
 */
public final class Sm2Algorithm {

    private static final BigDecimal EF_FLOOR = new BigDecimal("1.30");

    private Sm2Algorithm() {}

    public static Sm2Result calculate(int repetition, int intervalDays, BigDecimal easeFactor, int grade, LocalDate today) {
        if (grade < 0 || grade > 5) throw new IllegalArgumentException("grade must be 0-5, got: " + grade);

        BigDecimal newEf = computeNewEf(easeFactor, grade);

        int newRepetition;
        int newInterval;
        if (grade >= 3) {
            newRepetition = repetition + 1;
            newInterval = switch (newRepetition) {
                case 1 -> 1;
                case 2 -> 6;
                // DESIGN 4.2: intervalDays' = round(intervalDays × easeFactor) — the unprimed
                // (pre-update) ease factor, not EF'
                default -> (int) Math.round(intervalDays * easeFactor.doubleValue());
            };
        } else {
            newRepetition = 0;
            newInterval = 1;
        }

        return new Sm2Result(newRepetition, newInterval, newEf, today.plusDays(newInterval));
    }

    private static BigDecimal computeNewEf(BigDecimal ef, int grade) {
        double delta = 0.1 - (5 - grade) * (0.08 + (5 - grade) * 0.02);
        BigDecimal newEf = ef.add(BigDecimal.valueOf(delta)).setScale(2, RoundingMode.HALF_UP);
        return newEf.compareTo(EF_FLOOR) < 0 ? EF_FLOOR : newEf;
    }
}
