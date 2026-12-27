package com.book.mask.challenge.common;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.provider.Settings;
import android.util.Log;

import com.book.mask.config.ChallengeType;
import com.book.mask.constant.CloudConst;
import com.book.mask.constant.QuestionConst;
import com.book.mask.network.AppConfigManager;
import com.book.mask.personalize.ChallengeSettingsManager;
import com.book.mask.util.ArithmeticUtils;
import com.book.mask.util.ContentUtils;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 负责题型选择、题目生成、远程题目请求与缓存。
 */
public final class ChallengeQuestionProvider {

    private static final String TAG = "ChallengeProvider";
    private static final String FIRST_Q_REASON = "甲、乙、丙、丁四人参加比赛，名次各不相同。已知：\n" +
            "① 甲、乙中恰有一人是第一名；\n" +
            "② 若甲是第一名，则丙是第三名；\n" +
            "③ 若乙是第一名，则丁是第二名；\n" +
            "④ 丁比丙高一个名次。\n" +
            "问：谁是第二名\n" +
            "A. 甲 B. 乙 C. 丙 D. 丁\n"
            ;
    private static final String FIRST_A_REASON = "D";

    /** 匹配选项前缀（半角点），题干中的实体名是顿号「A、」或全角冒号「A：」，不会误配。 */
    private static final Pattern OPTION_PATTERN = Pattern.compile("([ABCD])\\.\\s*");

    /** 选项总字数（不含 A. 等标识）超过该值，则从 C 选项开始换到下一行；否则全部同行。 */
    private static final int OPTION_WRAP_THRESHOLD = 12;

    /**
     * 内置预置题：仅在缓存里还没有该题型的远程题时兜底（全新安装、或该档从未拉取成功）。
     * MIXED 与 REASONING 同为远程推理 / 应用题，共用同一道兜底题：
     * 否则远程题未就绪时会 fallback 成本地算术题，却仍按 MIXED 的小字号渲染。
     */
    private static final Map<ChallengeType, Question> PRESET_QUESTIONS;

    static {
        Map<ChallengeType, Question> presets = new EnumMap<>(ChallengeType.class);
        Question reasoningPreset = new Question(FIRST_Q_REASON, FIRST_A_REASON);
        presets.put(ChallengeType.REASONING, reasoningPreset);
        presets.put(ChallengeType.MIXED, reasoningPreset);
        PRESET_QUESTIONS = Collections.unmodifiableMap(presets);
    }

    /**
     * 用户切换推理题难度后立即预取该档题目。
     * 缓存按「题型 + 难度档」分别存放，新档位若从未拉取过，下次答题只能拿预置题。
     */
    public static void prefetchReasoning(Context context, int reasoningLevel) {
        new ChallengeQuestionProvider(context)
                .fetchLatestChallenge(ChallengeType.REASONING, reasoningLevel);
    }

    /**
     * 按悬浮窗算术题当前生效难度（默认 / 自定义位数与乘法档位）生成一道算术题文本。
     */
    public static String generateArithmeticQuestionText(Context context) {
        return generateArithmeticQuestionText(new ChallengeSettingsManager(context));
    }

    /**
     * 指定时段相关验证算术题：先取「用户自定义难度」与「APP 预设默认难度」二者的更难者作为基准，
     * 再在该基准上调高一档（加减法仅一个数增加 1 位，乘法仅较小乘数升 1 档，封顶不超过设置上限）。
     */
    public static String generateScheduleArithmeticQuestionText(Context context) {
        return generateScheduleArithmeticQuestionText(new ChallengeSettingsManager(context));
    }

    static String generateArithmeticQuestionText(ChallengeSettingsManager settingsManager) {
        String difficultyMode = settingsManager.getMathDifficultyMode();
        if (!"custom".equals(difficultyMode)) {
            return generateDefaultArithmeticQuestionText();
        }
        return generateArithmeticQuestionText(
                difficultyMode,
                settingsManager.getMathAdditionDigits(),
                settingsManager.getMathSubtractionDigits(),
                settingsManager.getMathMultiplicationMultiplierDigits(),
                settingsManager.getMathMultiplicationMultiplierTier(),
                settingsManager.getMathMultiplicationMultiplicandDigits(),
                settingsManager.getMathMultiplicationMultiplicandTier());
    }

    static String generateArithmeticQuestionText(
            String difficultyMode,
            int additionDigits,
            int subtractionDigits,
            int multiplierDigits,
            ArithmeticUtils.MultiplicationTier multiplierTier,
            int multiplicandDigits,
            ArithmeticUtils.MultiplicationTier multiplicandTier) {
        if ("custom".equals(difficultyMode)) {
            return ArithmeticUtils.customArithmetic(
                    additionDigits,
                    subtractionDigits,
                    multiplierDigits,
                    multiplierTier,
                    multiplicandDigits,
                    multiplicandTier);
        }
        return generateDefaultArithmeticQuestionText();
    }

    static String generateScheduleArithmeticQuestionText(ChallengeSettingsManager settingsManager) {
        String difficultyMode = settingsManager.getMathDifficultyMode();
        if (!"custom".equals(difficultyMode)) {
            return generateScheduleArithmeticQuestionText(
                    "default",
                    QuestionConst.ADD_LEN_DEFAULT,
                    QuestionConst.SUB_LEN_DEFAULT,
                    QuestionConst.MUL_FIRST_LEN_DEFAULT,
                    ArithmeticUtils.MultiplicationTier.UPPER_HALF,
                    QuestionConst.MUL_SECOND_LEN_DEFAULT,
                    ArithmeticUtils.MultiplicationTier.LOWER_HALF);
        }
        return generateScheduleArithmeticQuestionText(
                difficultyMode,
                settingsManager.getMathAdditionDigits(),
                settingsManager.getMathSubtractionDigits(),
                settingsManager.getMathMultiplicationMultiplierDigits(),
                settingsManager.getMathMultiplicationMultiplierTier(),
                settingsManager.getMathMultiplicationMultiplicandDigits(),
                settingsManager.getMathMultiplicationMultiplicandTier());
    }

    static String generateScheduleArithmeticQuestionText(
            String difficultyMode,
            int additionDigits,
            int subtractionDigits,
            int multiplierDigits,
            ArithmeticUtils.MultiplicationTier multiplierTier,
            int multiplicandDigits,
            ArithmeticUtils.MultiplicationTier multiplicandTier) {
        int baseAddDigits;
        int baseSubDigits;
        MulFactor baseMul1;
        MulFactor baseMul2;

        if (!"custom".equals(difficultyMode)) {
            baseAddDigits = QuestionConst.ADD_LEN_DEFAULT;
            baseSubDigits = QuestionConst.SUB_LEN_DEFAULT;
            baseMul1 = new MulFactor(
                    QuestionConst.MUL_FIRST_LEN_DEFAULT,
                    ArithmeticUtils.MultiplicationTier.UPPER_HALF);
            baseMul2 = new MulFactor(
                    QuestionConst.MUL_SECOND_LEN_DEFAULT,
                    ArithmeticUtils.MultiplicationTier.LOWER_HALF);
        } else {
            baseAddDigits = Math.min(
                    QuestionConst.ADD_LEN_MAX,
                    Math.max(additionDigits, QuestionConst.ADD_LEN_DEFAULT));
            baseSubDigits = Math.min(
                    QuestionConst.ADD_LEN_MAX,
                    Math.max(subtractionDigits, QuestionConst.SUB_LEN_DEFAULT));
            if (isMultiplicationAtLeastDefault(
                    multiplierDigits,
                    multiplierTier,
                    multiplicandDigits,
                    multiplicandTier)) {
                baseMul1 = new MulFactor(multiplierDigits, multiplierTier);
                baseMul2 = new MulFactor(multiplicandDigits, multiplicandTier);
            } else {
                boolean firstIsHarder = compareMultiplicationFactor(
                        multiplierDigits,
                        multiplierTier,
                        multiplicandDigits,
                        multiplicandTier) >= 0;
                MulFactor hard = firstIsHarder
                        ? new MulFactor(multiplierDigits, multiplierTier)
                        : new MulFactor(multiplicandDigits, multiplicandTier);
                MulFactor easy = firstIsHarder
                        ? new MulFactor(multiplicandDigits, multiplicandTier)
                        : new MulFactor(multiplierDigits, multiplierTier);

                MulFactor defaultHard = new MulFactor(
                        QuestionConst.MUL_FIRST_LEN_DEFAULT,
                        ArithmeticUtils.MultiplicationTier.UPPER_HALF);
                MulFactor defaultEasy = new MulFactor(
                        QuestionConst.MUL_SECOND_LEN_DEFAULT,
                        ArithmeticUtils.MultiplicationTier.LOWER_HALF);

                baseMul1 = compareMultiplicationFactor(
                        hard.digits, hard.tier, defaultHard.digits, defaultHard.tier) < 0
                        ? defaultHard : hard;
                baseMul2 = compareMultiplicationFactor(
                        easy.digits, easy.tier, defaultEasy.digits, defaultEasy.tier) < 0
                        ? defaultEasy : easy;
            }
        }

        int firstAddDigits = Math.min(QuestionConst.ADD_LEN_MAX, baseAddDigits + 1);
        int secondAddDigits = baseAddDigits;
        int minuendDigits = Math.min(QuestionConst.ADD_LEN_MAX, baseSubDigits + 1);
        int subtrahendDigits = baseSubDigits;

        MulFactor finalMul1 = baseMul1;
        MulFactor finalMul2 = baseMul2;
        if (compareMultiplicationFactor(
                baseMul1.digits, baseMul1.tier, baseMul2.digits, baseMul2.tier) <= 0) {
            finalMul1 = raiseMultiplicationFactor(baseMul1);
        } else {
            finalMul2 = raiseMultiplicationFactor(baseMul2);
        }

        return ArithmeticUtils.customArithmetic(
                firstAddDigits,
                secondAddDigits,
                minuendDigits,
                subtrahendDigits,
                finalMul1.digits,
                finalMul1.tier,
                finalMul2.digits,
                finalMul2.tier);
    }

    private static MulFactor raiseMultiplicationFactor(MulFactor factor) {
        int safeDigits = Math.max(
                QuestionConst.MUL_LEN_MIN,
                Math.min(QuestionConst.MUL_LEN_MAX, factor.digits));
        if (factor.tier != ArithmeticUtils.MultiplicationTier.UPPER_HALF) {
            return new MulFactor(safeDigits, ArithmeticUtils.MultiplicationTier.UPPER_HALF);
        }
        if (safeDigits < QuestionConst.MUL_LEN_MAX) {
            return new MulFactor(safeDigits + 1, ArithmeticUtils.MultiplicationTier.LOWER_HALF);
        }
        return new MulFactor(
                QuestionConst.MUL_LEN_MAX,
                ArithmeticUtils.MultiplicationTier.UPPER_HALF);
    }

    private static final class MulFactor {
        final int digits;
        final ArithmeticUtils.MultiplicationTier tier;

        MulFactor(int digits, ArithmeticUtils.MultiplicationTier tier) {
            this.digits = digits;
            this.tier = tier;
        }
    }

    private static String generateDefaultArithmeticQuestionText() {
        return ArithmeticUtils.customArithmetic(
                QuestionConst.ADD_LEN_DEFAULT,
                QuestionConst.SUB_LEN_DEFAULT,
                QuestionConst.MUL_FIRST_LEN_DEFAULT,
                ArithmeticUtils.MultiplicationTier.UPPER_HALF,
                QuestionConst.MUL_SECOND_LEN_DEFAULT,
                ArithmeticUtils.MultiplicationTier.LOWER_HALF);
    }

    private static boolean isMultiplicationAtLeastDefault(
            int multiplierDigits,
            ArithmeticUtils.MultiplicationTier multiplierTier,
            int multiplicandDigits,
            ArithmeticUtils.MultiplicationTier multiplicandTier) {
        boolean firstIsHarder = compareMultiplicationFactor(
                multiplierDigits,
                multiplierTier,
                multiplicandDigits,
                multiplicandTier) >= 0;
        int hardDigits = firstIsHarder ? multiplierDigits : multiplicandDigits;
        ArithmeticUtils.MultiplicationTier hardTier =
                firstIsHarder ? multiplierTier : multiplicandTier;
        int easyDigits = firstIsHarder ? multiplicandDigits : multiplierDigits;
        ArithmeticUtils.MultiplicationTier easyTier =
                firstIsHarder ? multiplicandTier : multiplierTier;

        return compareMultiplicationFactor(
                hardDigits,
                hardTier,
                QuestionConst.MUL_FIRST_LEN_DEFAULT,
                ArithmeticUtils.MultiplicationTier.UPPER_HALF) >= 0
                && compareMultiplicationFactor(
                easyDigits,
                easyTier,
                QuestionConst.MUL_SECOND_LEN_DEFAULT,
                ArithmeticUtils.MultiplicationTier.LOWER_HALF) >= 0;
    }

    private static int compareMultiplicationFactor(
            int firstDigits,
            ArithmeticUtils.MultiplicationTier firstTier,
            int secondDigits,
            ArithmeticUtils.MultiplicationTier secondTier) {
        int digitsDiff = Integer.compare(firstDigits, secondDigits);
        if (digitsDiff != 0) {
            return digitsDiff;
        }
        return Integer.compare(tierDifficultyRank(firstTier), tierDifficultyRank(secondTier));
    }

    private static int tierDifficultyRank(ArithmeticUtils.MultiplicationTier tier) {
        if (tier == ArithmeticUtils.MultiplicationTier.LOWER_HALF) {
            return 0;
        }
        if (tier == ArithmeticUtils.MultiplicationTier.UPPER_HALF) {
            return 2;
        }
        return 1;
    }

    private final Context context;
    private final ChallengeSettingsManager challengeSettingsManager;
    private final ChallengeQuestionCache questionCache = new ChallengeQuestionCache();
    private final Random random = new Random();

    ChallengeQuestionProvider(Context context) {
        this.context = context;
        this.challengeSettingsManager = new ChallengeSettingsManager(context);
    }

    ChallengeType selectType() {
        ChallengeType configuredType = challengeSettingsManager.getChallengeType();
        if (configuredType != ChallengeType.MIXED) {
            return configuredType;
        }
        // 命中非算术分支：以 MIXED 透传，由 /challenge 接口按 type=1 返回推理 / 应用题等非算术题目。
        return random.nextDouble() < AppConfigManager.getMixedReasoningQuizRatio()
                ? ChallengeType.MIXED
                : ChallengeType.ARITHMETIC;
    }

    Question getQuestion(ChallengeType type) {
        if (type == ChallengeType.ARITHMETIC) {
            return generateArithmeticQuestion();
        }

        int reasoningLevel = reasoningLevelOf(type);
        Question question = questionCache.get(type, reasoningLevel);
        Log.d(TAG, (question == null ? "缓存中没有" : "使用缓存的") + type.getDisplayName());
        // 当次出题用已缓存的题，本次请求拉到的新题留给下次出题
        fetchLatestChallenge(type, reasoningLevel);

        if (question == null) {
            question = PRESET_QUESTIONS.get(type);
        }
        // 推理 / 混合题每次出题重新打乱选项并同步更正答案，防止记住选项位置；
        // 缓存里保留原始题，供下次重新随机。
        return randomizeOptions(question);
    }

    /** 仅推理题按用户设置分档，混合题统一走默认档。 */
    private int reasoningLevelOf(ChallengeType type) {
        return type == ChallengeType.REASONING
                ? challengeSettingsManager.getReasoningDifficultyLevel()
                : ChallengeSettingsManager.REASONING_LEVEL_DEFAULT;
    }

    /**
     * 打乱题干末尾选项块中 A/B/C/D 的顺序，并按选项文本重映射 answer。
     * 题干正文（选项区之前）若也含「A.」等前缀则不随机化，原样返回；无选项的题（数字 / 文本答案）也原样返回。
     */
    private Question randomizeOptions(Question question) {
        String content = question.getContent();
        String answer = question.getAnswer();

        Matcher first = OPTION_PATTERN.matcher(content);
        if (!first.find()) {
            return question;
        }
        int start = first.start();
        // 防御：题干正文里出现「A.」等选项前缀，说明误配，保守不随机化
        if (OPTION_PATTERN.matcher(content.substring(0, start)).find()) {
            return question;
        }

        String optsArea = content.substring(start);
        Matcher om = OPTION_PATTERN.matcher(optsArea);
        List<String> letters = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        List<Integer> starts = new ArrayList<>();
        List<Integer> ends = new ArrayList<>();
        while (om.find()) {
            starts.add(om.start());
            ends.add(om.end());
            letters.add(om.group(1));
        }
        int count = letters.size();
        if (count < 2) {
            return question;
        }
        for (int i = 0; i < count; i++) {
            int textStart = (i == 0) ? 0 : ends.get(i - 1);
            texts.add(optsArea.substring(textStart, starts.get(i)).trim());
        }
        texts.add(optsArea.substring(ends.get(count - 1)).trim());
        // 第一个选项前缀前是空串占位，去掉后 texts[i] 与 letters[i] 一一对应
        if (!texts.isEmpty() && texts.get(0).isEmpty()) {
            texts.remove(0);
        }
        if (texts.size() != letters.size()) {
            return question;
        }

        int answerIndex = letters.indexOf(answer);
        if (answerIndex < 0) {
            return question;
        }
        String correctText = texts.get(answerIndex);
        // 选项文本必须唯一，否则无法可靠重映射
        Set<String> uniqueTexts = new HashSet<>(texts);
        if (uniqueTexts.size() != texts.size()) {
            return question;
        }

        List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            indices.add(i);
        }
        Collections.shuffle(indices, random);

        // 选项总字数（去空格，不含 A. 等标识）超过阈值则从 C 选项开始换行，否则全部同行
        int totalChars = 0;
        for (String text : texts) {
            totalChars += text.replace(" ", "").length();
        }
        boolean wrapFromC = totalChars > OPTION_WRAP_THRESHOLD;

        StringBuilder builder = new StringBuilder(content.substring(0, start).trim());
        String[] newLetters = new String[count];
        for (int i = 0; i < count; i++) {
            newLetters[i] = String.valueOf((char) ('A' + i));
            if (i == 0) {
                builder.append('\n');
            } else if (wrapFromC && i == 2) {
                builder.append('\n');
            } else {
                builder.append("  ");
            }
            builder.append(newLetters[i]).append(". ").append(texts.get(indices.get(i)));
        }
        String newAnswer = null;
        for (int i = 0; i < count; i++) {
            if (texts.get(indices.get(i)).equals(correctText)) {
                newAnswer = newLetters[i];
                break;
            }
        }
        return new Question(builder.toString(), newAnswer);
    }

    private Question generateArithmeticQuestion() {
        String question = generateArithmeticQuestionText(challengeSettingsManager);
        return new Question(question, String.valueOf(ArithmeticUtils.getMathAnswer(question)));
    }

    private static final java.util.Set<String> IN_FLIGHT_FETCH_KEYS =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void fetchLatestChallenge(ChallengeType type, int reasoningLevel) {
        String fetchKey = type.name() + ":" + reasoningLevel;
        if (!IN_FLIGHT_FETCH_KEYS.add(fetchKey)) {
            Log.d(TAG, type.getDisplayName() + "正在拉取中，跳过重复请求");
            return;
        }
        Log.d(TAG, "开始获取最新" + type.getDisplayName());
        new Thread(() -> {
            try {
                String remoteChallenge = httpObtainChallenge(type, reasoningLevel);
                cacheRemoteQuestion(type, reasoningLevel, remoteChallenge);
            } catch (Exception e) {
                Log.e(TAG, "获取" + type.getDisplayName() + "时发生异常", e);
            } finally {
                IN_FLIGHT_FETCH_KEYS.remove(fetchKey);
            }
        }).start();
    }

    private void cacheRemoteQuestion(
            ChallengeType type, int reasoningLevel, String remoteChallenge) throws Exception {
        if (remoteChallenge == null) {
            Log.w(TAG, "获取" + type.getDisplayName() + "失败");
            return;
        }
        JSONObject jsonResponse = new JSONObject(remoteChallenge);
        if (jsonResponse.isNull("question") || jsonResponse.isNull("answer")) {
            Log.w(TAG, "获取" + type.getDisplayName() + "响应缺少 question 或 answer");
            return;
        }
        Question question = new Question(
                jsonResponse.getString("question"),
                jsonResponse.getString("answer"));
        questionCache.put(type, reasoningLevel, question);
        Log.d(TAG, type.getDisplayName() + "获取成功并已缓存");
    }

    private String httpObtainChallenge(ChallengeType type, int reasoningLevel) {
        try {
            JSONObject request = createBaseRequest();
            request.put("type", type.getRequestType());
            if (type == ChallengeType.REASONING || type == ChallengeType.MIXED) {
                request.put("level", type == ChallengeType.REASONING
                        ? reasoningLevel
                        : ChallengeSettingsManager.REASONING_LEVEL_DEFAULT);
            }
            Log.d(TAG, "调用challenge接口, 请求参数: " + request);
            String response = ContentUtils.doHttpPost(
                    CloudConst.DOMAIN_URL + CloudConst.CHALLENGE,
                    request.toString(),
                    java.util.Collections.singletonMap("Accept", "application/json"));
            return ContentUtils.parseRespJson(response);
        } catch (Exception e) {
            Log.e(TAG, "HTTP请求题目异常", e);
            return null;
        }
    }

    private JSONObject createBaseRequest() throws Exception {
        String androidId = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ANDROID_ID);
        PackageInfo packageInfo = context.getPackageManager()
                .getPackageInfo(context.getPackageName(), 0);
        JSONObject request = new JSONObject();
        request.put("devId", androidId);
        request.put("version", packageInfo.versionName);
        return request;
    }

    static final class Question {
        private final String content;
        private final String answer;

        Question(String content, String answer) {
            this.content = content;
            this.answer = answer;
        }

        String getContent() {
            return content;
        }

        String getAnswer() {
            return answer;
        }
    }
}
