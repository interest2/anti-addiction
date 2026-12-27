package com.book.mask.challenge.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.book.mask.constant.QuestionConst;
import com.book.mask.util.ArithmeticUtils;
import com.book.mask.util.ArithmeticUtils.MultiplicationTier;

import org.junit.Test;

public class ChallengeQuestionProviderTest {

    private static final int SAMPLE_COUNT = 200;

    @Test
    public void defaultAndUnknownModes_matchFloatingWindowDefaultDifficulty() {
        String[] modes = {"default", "unknown", ""};
        for (String mode : modes) {
            for (int i = 0; i < SAMPLE_COUNT; i++) {
                String question = ChallengeQuestionProvider.generateArithmeticQuestionText(
                        mode,
                        QuestionConst.ADD_LEN_MAX,
                        QuestionConst.ADD_LEN_MIN,
                        QuestionConst.MUL_LEN_MAX,
                        MultiplicationTier.LOWER_HALF,
                        QuestionConst.MUL_LEN_MAX,
                        MultiplicationTier.UPPER_HALF);
                assertQuestionMatches(
                        question,
                        QuestionConst.ADD_LEN_DEFAULT,
                        QuestionConst.ADD_LEN_DEFAULT,
                        QuestionConst.SUB_LEN_DEFAULT,
                        QuestionConst.SUB_LEN_DEFAULT,
                        QuestionConst.MUL_FIRST_LEN_DEFAULT,
                        3,
                        9,
                        QuestionConst.MUL_SECOND_LEN_DEFAULT,
                        1,
                        2);
            }
        }
    }

    @Test
    public void customMode_matchesConfiguredDigitsAndTiers() {
        int addLen = 6;
        int subLen = 4;
        int mulFirstLen = 3;
        int mulSecondLen = 2;
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateArithmeticQuestionText(
                    "custom",
                    addLen,
                    subLen,
                    mulFirstLen,
                    MultiplicationTier.LOWER_HALF,
                    mulSecondLen,
                    MultiplicationTier.UPPER_HALF);
            assertQuestionMatches(
                    question,
                    addLen,
                    addLen,
                    subLen,
                    subLen,
                    mulFirstLen,
                    1,
                    2,
                    mulSecondLen,
                    3,
                    9);
        }
    }

    @Test
    public void schedule_defaultAndUnknownModes_raiseOneTierAboveDefault() {
        String[] modes = {"default", "unknown", ""};
        for (String mode : modes) {
            for (int i = 0; i < SAMPLE_COUNT; i++) {
                String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                        mode,
                        QuestionConst.ADD_LEN_MAX,
                        QuestionConst.ADD_LEN_MAX,
                        QuestionConst.MUL_LEN_MAX,
                        MultiplicationTier.UPPER_HALF,
                        QuestionConst.MUL_LEN_MAX,
                        MultiplicationTier.UPPER_HALF);
                assertQuestionMatches(
                        question,
                        6,
                        5,
                        6,
                        5,
                        2,
                        3,
                        9,
                        2,
                        3,
                        9);
            }
        }
    }

    @Test
    public void schedule_customAllEasier_raisesOneTierAboveDefault() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    4,
                    4,
                    2,
                    MultiplicationTier.LOWER_HALF,
                    2,
                    MultiplicationTier.LOWER_HALF);
            assertQuestionMatches(
                    question,
                    6,
                    5,
                    6,
                    5,
                    2,
                    3,
                    9,
                    2,
                    3,
                    9);
        }
    }

    @Test
    public void schedule_customSwappedEquivalentMultiplication_raisesSmallerToUpper() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    5,
                    5,
                    2,
                    MultiplicationTier.LOWER_HALF,
                    2,
                    MultiplicationTier.UPPER_HALF);
            assertQuestionMatches(
                    question,
                    6,
                    5,
                    6,
                    5,
                    2,
                    3,
                    9,
                    2,
                    3,
                    9);
        }
    }

    @Test
    public void schedule_customBothUpperMultiplication_raisesFirstFactorToThreeLower() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    5,
                    5,
                    2,
                    MultiplicationTier.UPPER_HALF,
                    2,
                    MultiplicationTier.UPPER_HALF);
            assertQuestionMatches(
                    question,
                    6,
                    5,
                    6,
                    5,
                    3,
                    1,
                    2,
                    2,
                    3,
                    9);
        }
    }

    @Test
    public void schedule_customMixedFirstSmaller_raisesOnlySmallerFactor() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    4,
                    6,
                    2,
                    MultiplicationTier.LOWER_HALF,
                    3,
                    MultiplicationTier.LOWER_HALF);
            assertQuestionMatches(
                    question,
                    6,
                    5,
                    7,
                    6,
                    2,
                    3,
                    9,
                    3,
                    1,
                    2);
        }
    }

    @Test
    public void schedule_customThreeLowerTimesTwoUpper_raisesTwoUpperToThreeLower() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    5,
                    5,
                    3,
                    MultiplicationTier.LOWER_HALF,
                    2,
                    MultiplicationTier.UPPER_HALF);
            assertQuestionMatches(
                    question,
                    6,
                    5,
                    6,
                    5,
                    3,
                    1,
                    2,
                    3,
                    1,
                    2);
        }
    }

    @Test
    public void schedule_customNearMax_capsAddSubAtSevenAndRaisesMulToBothUpper() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    6,
                    7,
                    4,
                    MultiplicationTier.UPPER_HALF,
                    4,
                    MultiplicationTier.LOWER_HALF);
            assertQuestionMatches(
                    question,
                    7,
                    6,
                    7,
                    7,
                    4,
                    3,
                    9,
                    4,
                    3,
                    9);
        }
    }

    @Test
    public void schedule_customAtMax_staysCapped() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText(
                    "custom",
                    7,
                    7,
                    4,
                    MultiplicationTier.UPPER_HALF,
                    4,
                    MultiplicationTier.UPPER_HALF);
            assertQuestionMatches(
                    question,
                    7,
                    7,
                    7,
                    7,
                    4,
                    3,
                    9,
                    4,
                    3,
                    9);
        }
    }

    @Test
    public void arithmeticUtils_unequalAddAndSub_haveExactDigitsAndPositiveDiff() {
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String[] add65 = ArithmeticUtils.hardAdd(6, 5).split(",");
            assertEquals(6, add65[0].length());
            assertEquals(5, add65[1].length());
            assertTrue(Integer.parseInt(add65[0]) >= 100000);
            assertTrue(Integer.parseInt(add65[1]) >= 10000);

            String[] add56 = ArithmeticUtils.hardAdd(5, 6).split(",");
            assertEquals(5, add56[0].length());
            assertEquals(6, add56[1].length());
            assertTrue(Integer.parseInt(add56[0]) >= 10000);
            assertTrue(Integer.parseInt(add56[1]) >= 100000);

            String[] sub65 = ArithmeticUtils.hardSub(6, 5).split(",");
            assertEquals(6, sub65[0].length());
            assertEquals(5, sub65[1].length());
            assertTrue(Integer.parseInt(sub65[0]) > Integer.parseInt(sub65[1]));
            assertTrue(Integer.parseInt(sub65[1]) >= 10000);
        }
    }

    private static void assertQuestionMatches(
            String question,
            int expectedAddFirstLen,
            int expectedAddSecondLen,
            int expectedSubFirstLen,
            int expectedSubSecondLen,
            int expectedMulFirstLen,
            int expectedMulFirstMinLead,
            int expectedMulFirstMaxLead,
            int expectedMulSecondLen,
            int expectedMulSecondMinLead,
            int expectedMulSecondMaxLead) {
        assertTrue("question should end with ' = ?': " + question, question.endsWith(" = ?"));
        String[] parts = question.replace(" = ?", "").split(" ");
        assertEquals("unexpected parts for: " + question, 3, parts.length);

        String left = parts[0];
        String op = parts[1];
        String right = parts[2];
        int num1 = Integer.parseInt(left);
        int num2 = Integer.parseInt(right);
        int actualAnswer = ArithmeticUtils.getMathAnswer(question);

        switch (op) {
            case "+":
                assertEquals("add left digits: " + question, expectedAddFirstLen, left.length());
                assertEquals("add right digits: " + question, expectedAddSecondLen, right.length());
                assertEquals("add answer: " + question, num1 + num2, actualAnswer);
                break;
            case "-":
                assertEquals("sub left digits: " + question, expectedSubFirstLen, left.length());
                assertEquals("sub right digits: " + question, expectedSubSecondLen, right.length());
                assertTrue("sub result should be positive: " + question, num1 - num2 > 0);
                assertEquals("sub answer: " + question, num1 - num2, actualAnswer);
                break;
            case "×":
                assertEquals("mul first digits: " + question, expectedMulFirstLen, left.length());
                assertEquals("mul second digits: " + question, expectedMulSecondLen, right.length());
                int firstLead = left.charAt(0) - '0';
                int secondLead = right.charAt(0) - '0';
                assertTrue(
                        "mul first lead out of range: " + question,
                        firstLead >= expectedMulFirstMinLead && firstLead <= expectedMulFirstMaxLead);
                assertTrue(
                        "mul second lead out of range: " + question,
                        secondLead >= expectedMulSecondMinLead && secondLead <= expectedMulSecondMaxLead);
                assertEquals("mul answer: " + question, num1 * num2, actualAnswer);
                break;
            default:
                throw new AssertionError("unexpected operator: " + op + " in " + question);
        }
    }
}
