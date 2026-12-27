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
    public void schedule_unifiedDifficulty_usesSixDigitAddSubAndThreeDigitMul() {
        assertEquals(6, QuestionConst.ADD_LEN_SCHEDULE);
        assertEquals(6, QuestionConst.SUB_LEN_SCHEDULE);
        assertEquals(3, QuestionConst.MUL_FIRST_SCHEDULE);
        assertEquals(3, QuestionConst.MUL_SECOND_SCHEDULE);

        boolean seenAdd = false;
        boolean seenSub = false;
        boolean seenMul = false;
        for (int i = 0; i < SAMPLE_COUNT; i++) {
            String question = ChallengeQuestionProvider.generateScheduleArithmeticQuestionText();
            assertQuestionMatches(question, 6, 6, 6, 6, 3, 2, 9, 3, 2, 9);
            if (question.contains(" + ")) {
                seenAdd = true;
            } else if (question.contains(" - ")) {
                seenSub = true;
            } else if (question.contains(" × ")) {
                seenMul = true;
            }
        }
        assertTrue("expected addition questions in sample", seenAdd);
        assertTrue("expected subtraction questions in sample", seenSub);
        assertTrue("expected multiplication questions in sample", seenMul);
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
