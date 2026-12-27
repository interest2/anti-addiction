package com.book.mask.util;

import java.util.Random;

public class ArithmeticUtils {

    public enum MultiplicationTier {
        FULL_RANGE("full_range", 2, 9),
        LOWER_HALF("lower_half", 1, 2),
        UPPER_HALF("upper_half", 3, 9);

        private final String preferenceValue;
        private final int leadingDigitMin;
        private final int leadingDigitMax;

        MultiplicationTier(String preferenceValue, int leadingDigitMin, int leadingDigitMax) {
            this.preferenceValue = preferenceValue;
            this.leadingDigitMin = leadingDigitMin;
            this.leadingDigitMax = leadingDigitMax;
        }

        public String getPreferenceValue() {
            return preferenceValue;
        }

        private int randomLeadingDigit(Random random) {
            return random.nextInt(leadingDigitMax - leadingDigitMin + 1) + leadingDigitMin;
        }

        public static MultiplicationTier fromPreferenceValue(String preferenceValue) {
            for (MultiplicationTier tier : values()) {
                if (tier.preferenceValue.equals(preferenceValue)) {
                    return tier;
                }
            }
            return LOWER_HALF;
        }
    }

    /**
     * 生成算术题（自定义位数，乘法使用完整数字范围）
     */
    public static String customArithmetic(
            int addendLen,
            int subtrahendLen,
            int multiplierLen,
            int multiplicandLen) {
        return customArithmetic(
                addendLen,
                subtrahendLen,
                multiplierLen,
                MultiplicationTier.FULL_RANGE,
                multiplicandLen,
                MultiplicationTier.FULL_RANGE);
    }

    /**
     * 生成算术题（自定义位数和乘法档位）
     */
    public static String customArithmetic(
            int addendLen,
            int subtrahendLen,
            int multiplierLen,
            MultiplicationTier multiplierTier,
            int multiplicandLen,
            MultiplicationTier multiplicandTier) {
        return customArithmetic(
                addendLen,
                addendLen,
                subtrahendLen,
                subtrahendLen,
                multiplierLen,
                multiplierTier,
                multiplicandLen,
                multiplicandTier);
    }

    /**
     * 生成算术题（加减法支持不等位数，乘法支持自定义位数与档位）
     */
    public static String customArithmetic(
            int firstAddendLen,
            int secondAddendLen,
            int minuendLen,
            int subtrahendLen,
            int multiplierLen,
            MultiplicationTier multiplierTier,
            int multiplicandLen,
            MultiplicationTier multiplicandTier) {
        Random random = new Random();
        int operationType = random.nextInt(3); // 0: 加, 1: 减, 2: 乘
        String[] addTemp;

        int num1, num2;
        String operator;
        switch (operationType) {
            case 0: // 加法
                addTemp = hardAdd(firstAddendLen, secondAddendLen).split(",");
                num1 = Integer.parseInt(addTemp[0]);
                num2 = Integer.parseInt(addTemp[1]);
                operator = "+";
                break;
            case 1: // 减法
                String[] subTemp = hardSub(minuendLen, subtrahendLen).split(",");
                num1 = Integer.parseInt(subTemp[0]);
                num2 = Integer.parseInt(subTemp[1]);
                operator = "-";
                break;
            case 2: // 乘法
                String[] mulTemp = hardMul(
                        multiplierLen,
                        multiplierTier,
                        multiplicandLen,
                        multiplicandTier).split(",");
                num1 = Integer.parseInt(mulTemp[0]);
                num2 = Integer.parseInt(mulTemp[1]);
                operator = "×";
                break;
            default:
                addTemp = hardAdd(firstAddendLen, secondAddendLen).split(",");
                num1 = Integer.parseInt(addTemp[0]);
                num2 = Integer.parseInt(addTemp[1]);
                operator = "+";
        }
        return num1 + " " + operator + " " + num2 + " = ?";
    }

    public static String hardMul(int multiplierLen, int multiplicandLen) {
        return hardMul(
                multiplierLen,
                MultiplicationTier.FULL_RANGE,
                multiplicandLen,
                MultiplicationTier.FULL_RANGE);
    }

    public static String hardMul(
            int multiplierLen,
            MultiplicationTier multiplierTier,
            int multiplicandLen,
            MultiplicationTier multiplicandTier) {
        int safeMultiplierLen = Math.max(1, Math.min(4, multiplierLen));
        int safeMultiplicandLen = Math.max(1, Math.min(4, multiplicandLen));
        MultiplicationTier safeMultiplierTier =
                multiplierTier != null ? multiplierTier : MultiplicationTier.FULL_RANGE;
        MultiplicationTier safeMultiplicandTier =
                multiplicandTier != null ? multiplicandTier : MultiplicationTier.FULL_RANGE;
        Random random = new Random();
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();

        int firstInit = safeMultiplierTier.randomLeadingDigit(random);
        int secondInit = safeMultiplicandTier.randomLeadingDigit(random);

        first.append(firstInit);
        second.append(secondInit);

        createMulNum(safeMultiplierLen, first, firstInit);
        createMulNum(safeMultiplicandLen, second, secondInit);
        return first + "," + second;
    }

    private static void createMulNum(int mulLen, StringBuilder initialNumChar, int initialNum) {
        String digitCandidates = "2345678".replace(String.valueOf(initialNum), "");
        Random random = new Random();
        for (int i = 0; i < mulLen - 1; i++) {
            char randomDigit = digitCandidates.charAt(random.nextInt(digitCandidates.length()));
            initialNumChar.append(randomDigit);
        }
    }

    public static String hardAdd(int addLen){
        int safeAddLen = Math.max(2, Math.min(9, addLen));
        Random random = new Random();
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();

        int firstInit = random.nextInt(9) + 1;
        int secondInit = random.nextInt(9) + 1;

        first.append(firstInit);
        second.append(secondInit);

        int easyIndex = random.nextInt(4);

        for (int i = 0; i < safeAddLen - 1; i++) {
            /* 每位的两两之和尽量大于 10 */
            int a = random.nextInt(10);
            int b = random.nextInt(a + 1) + 9 - a;
            /* 某位可以不大于 10 */
            if(i == easyIndex){
                b = random.nextInt(10);
            }

            first.append(a);
            second.append(b);
        }
        return first + "," + second;
    }

    public static String hardAdd(int firstAddendLen, int secondAddendLen) {
        int safeFirstLen = Math.max(2, Math.min(9, firstAddendLen));
        int safeSecondLen = Math.max(2, Math.min(9, secondAddendLen));
        if (safeFirstLen == safeSecondLen) {
            return hardAdd(safeFirstLen);
        }
        if (safeFirstLen < safeSecondLen) {
            String[] swapped = hardAdd(safeSecondLen, safeFirstLen).split(",");
            return swapped[1] + "," + swapped[0];
        }

        Random random = new Random();
        int prefixLen = safeFirstLen - safeSecondLen;
        int commonLen = safeSecondLen;
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();

        first.append(random.nextInt(9) + 1);
        for (int i = 1; i < prefixLen; i++) {
            first.append(random.nextInt(10));
        }

        int secondLead = random.nextInt(9) + 1;
        int firstAlignedLead = random.nextInt(secondLead + 1) + 9 - secondLead;
        first.append(firstAlignedLead);
        second.append(secondLead);

        int easyIndex = random.nextInt(4);
        for (int i = 0; i < commonLen - 1; i++) {
            int a = random.nextInt(10);
            int b = random.nextInt(a + 1) + 9 - a;
            if (i == easyIndex) {
                b = random.nextInt(10);
            }
            first.append(a);
            second.append(b);
        }
        return first + "," + second;
    }

    public static String hardSub(int subLen){
        int safeSubLen = Math.max(2, Math.min(9, subLen));
        Random random = new Random();
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();

        int firstInit = random.nextInt(8) + 2;
        int secondInit = random.nextInt(firstInit - 1) + 1;

        first.append(firstInit);
        second.append(secondInit);

        boolean easy =  (firstInit + secondInit) % 2 == 0;
        int easyIndex = -1;
        if(easy){
            /* 允许某一位的被减数 比 减数 大 */
            easyIndex = random.nextInt(safeSubLen - 1);
        }

        for (int i = 0; i < safeSubLen - 1; i++) {
            int a = random.nextInt(9);

            int b;
            /* 允许某一位的被减数 比 减数 大 */
            if(i == easyIndex){
                b = random.nextInt(a + 1);
            }else {
                b = random.nextInt(10 - a) + a;
            }
            /* 避免 两数的尾数相同 */
            if(i == safeSubLen - 2 && a == b){
                b = a + 1 + random.nextInt(9 - b);
            }

            first.append(a);
            second.append(b);
        }
        return first + "," + second;
    }

    public static String hardSub(int minuendLen, int subtrahendLen) {
        int safeMinuendLen = Math.max(2, Math.min(9, minuendLen));
        int safeSubtrahendLen = Math.max(2, Math.min(safeMinuendLen, subtrahendLen));
        if (safeMinuendLen == safeSubtrahendLen) {
            return hardSub(safeMinuendLen);
        }

        Random random = new Random();
        int prefixLen = safeMinuendLen - safeSubtrahendLen;
        int commonLen = safeSubtrahendLen;
        StringBuilder first = new StringBuilder();
        StringBuilder second = new StringBuilder();

        int firstInit = random.nextInt(9) + 1;
        first.append(firstInit);
        for (int i = 1; i < prefixLen; i++) {
            first.append(random.nextInt(10));
        }

        int aLead = random.nextInt(9);
        int minB = Math.max(1, aLead);
        int bLead = random.nextInt(10 - minB) + minB;
        first.append(aLead);
        second.append(bLead);

        boolean easy = (firstInit + bLead) % 2 == 0;
        int easyIndex = easy ? random.nextInt(commonLen - 1) : -1;

        for (int i = 0; i < commonLen - 1; i++) {
            int a = random.nextInt(9);
            int b;
            if (i == easyIndex) {
                b = random.nextInt(a + 1);
            } else {
                b = random.nextInt(10 - a) + a;
            }
            if (i == commonLen - 2 && a == b) {
                b = a + 1 + random.nextInt(9 - b);
            }
            first.append(a);
            second.append(b);
        }
        return first + "," + second;
    }

    /**
     * 计算算术题答案
     */
    public static int getMathAnswer(String question) {
        // 解析题目计算答案
        String[] parts = question.replace(" = ?", "").split(" ");
        int num1 = Integer.parseInt(parts[0]);
        String operator = parts[1];
        int num2 = Integer.parseInt(parts[2]);

        switch (operator) {
            case "+":
                return num1 + num2;
            case "-":
                return num1 - num2;
            case "×":
                return num1 * num2;
            default:
                return num1 + num2;
        }
    }

}
