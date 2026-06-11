package dev.shgolf.anki.srs;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.*;

class Sm2AlgorithmTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 6, 11);
    private static final BigDecimal DEFAULT_EF = new BigDecimal("2.50");

    // --- 正解ケース ---

    @Test
    void firstCorrect_intervalIs1() {
        Sm2Result result = Sm2Algorithm.calculate(0, 0, DEFAULT_EF, 5, TODAY);
        assertThat(result.repetition()).isEqualTo(1);
        assertThat(result.intervalDays()).isEqualTo(1);
        assertThat(result.nextReviewDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void secondCorrect_intervalIs6() {
        Sm2Result result = Sm2Algorithm.calculate(1, 1, DEFAULT_EF, 5, TODAY);
        assertThat(result.repetition()).isEqualTo(2);
        assertThat(result.intervalDays()).isEqualTo(6);
        assertThat(result.nextReviewDate()).isEqualTo(TODAY.plusDays(6));
    }

    @Test
    void thirdCorrect_intervalUsesPreUpdateEf() {
        // DESIGN 4.2: intervalDays' = round(intervalDays × easeFactor) with the input (pre-update) EF
        Sm2Result third = Sm2Algorithm.calculate(2, 6, DEFAULT_EF, 5, TODAY);
        assertThat(third.repetition()).isEqualTo(3);
        // round(6 * 2.50) = 15 — NOT round(6 * 2.60) = 16
        assertThat(third.intervalDays()).isEqualTo(15);
        // EF is still updated for the next review: 2.50 + 0.1 = 2.60
        assertThat(third.easeFactor()).isEqualByComparingTo(new BigDecimal("2.60"));
    }

    // --- 不正解でリセット ---

    @Test
    void incorrectGrade_resetsRepetitionAndInterval() {
        Sm2Result result = Sm2Algorithm.calculate(3, 10, DEFAULT_EF, 1, TODAY);
        assertThat(result.repetition()).isEqualTo(0);
        assertThat(result.intervalDays()).isEqualTo(1);
        assertThat(result.nextReviewDate()).isEqualTo(TODAY.plusDays(1));
    }

    @Test
    void grade2_isAlsoIncorrect() {
        Sm2Result result = Sm2Algorithm.calculate(5, 20, DEFAULT_EF, 2, TODAY);
        assertThat(result.repetition()).isEqualTo(0);
        assertThat(result.intervalDays()).isEqualTo(1);
    }

    @Test
    void grade3_isCorrect() {
        Sm2Result result = Sm2Algorithm.calculate(0, 0, DEFAULT_EF, 3, TODAY);
        assertThat(result.repetition()).isEqualTo(1);
        assertThat(result.intervalDays()).isEqualTo(1);
    }

    // --- EF 下限 1.3 ---

    @Test
    void repeatedGrade0_efClampsAt1_3() {
        BigDecimal ef = DEFAULT_EF;
        Sm2Result result = null;
        for (int i = 0; i < 10; i++) {
            result = Sm2Algorithm.calculate(0, 0, ef, 0, TODAY);
            ef = result.easeFactor();
        }
        assertThat(result.easeFactor()).isEqualByComparingTo(new BigDecimal("1.30"));
    }

    @Test
    void grade0_efDecreases() {
        Sm2Result result = Sm2Algorithm.calculate(0, 0, DEFAULT_EF, 0, TODAY);
        // EF' = 2.50 + (0.1 - 5 * (0.08 + 5 * 0.02)) = 2.50 + (0.1 - 0.90) = 1.70
        assertThat(result.easeFactor()).isEqualByComparingTo(new BigDecimal("1.70"));
    }

    @Test
    void grade5_efIncreases() {
        Sm2Result result = Sm2Algorithm.calculate(0, 0, DEFAULT_EF, 5, TODAY);
        // EF' = 2.50 + 0.1 = 2.60
        assertThat(result.easeFactor()).isEqualByComparingTo(new BigDecimal("2.60"));
    }

    // --- バリデーション ---

    @Test
    void invalidGrade_throwsException() {
        assertThatThrownBy(() -> Sm2Algorithm.calculate(0, 0, DEFAULT_EF, 6, TODAY))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Sm2Algorithm.calculate(0, 0, DEFAULT_EF, -1, TODAY))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
