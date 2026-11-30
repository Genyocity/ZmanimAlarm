package com.zmanim.alarm;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HalakhaYomitProvider {

    private static final String PREFS_NAME = "halakha_yomit_mishnah_berurah_v2";
    private static final int LOOKBACK_DAYS = 14;
    private static final int LOOKAHEAD_DAYS = 30;
    private static final int TARGET_PAGE_CHARS = 1800; // Roughly 1 printed page, broken cleanly at Se'if boundaries
    private static final int MAX_SIMAN = 697;

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static volatile boolean isSyncing = false;

    public static class DailyHalakha {
        public final String dateStr;
        public final String rangeTag;
        public final String referenceTitle;
        public final String hebrewText;
        public final String englishText;
        public final boolean isLiveFetched;

        public DailyHalakha(String dateStr, String rangeTag, String referenceTitle,
                            String hebrewText, String englishText, boolean isLiveFetched) {
            this.dateStr = dateStr;
            this.rangeTag = rangeTag;
            this.referenceTitle = referenceTitle;
            this.hebrewText = hebrewText;
            this.englishText = englishText;
            this.isLiveFetched = isLiveFetched;
        }
    }

    private static SharedPreferences getPrefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static DailyHalakha getForDate(Context context, LocalDate date) {
        SharedPreferences prefs = getPrefs(context);
        String key = "entry_" + date.toString();
        String jsonStr = prefs.getString(key, null);
        if (jsonStr != null) {
            try {
                JSONObject obj = new JSONObject(jsonStr);
                return new DailyHalakha(
                        date.toString(),
                        obj.optString("rangeTag", "Siman 1"),
                        obj.optString("title", "Mishnah Berurah"),
                        obj.optString("hebrew", ""),
                        obj.optString("english", ""),
                        obj.optBoolean("live", false)
                );
            } catch (Exception ignored) {
            }
        }
        return getBuiltInFallback(date);
    }

    public static int getCachedDayCount(Context context) {
        SharedPreferences prefs = getPrefs(context);
        LocalDate today = LocalDate.now();
        int count = 0;
        for (int i = -LOOKBACK_DAYS; i <= LOOKAHEAD_DAYS; i++) {
            LocalDate d = today.plusDays(i);
            String jsonStr = prefs.getString("entry_" + d.toString(), null);
            if (jsonStr != null && jsonStr.contains("\"live\":true")) {
                count++;
            }
        }
        return count;
    }

    public static void ensureRollingBufferSynced(Context context, Runnable onUpdatedCallback) {
        if (isSyncing) return;
        isSyncing = true;
        final Context appCtx = context.getApplicationContext();

        EXECUTOR.execute(() -> {
            try {
                SharedPreferences prefs = getPrefs(appCtx);
                LocalDate today = LocalDate.now();

                // Prune entries older than 14 days ago
                LocalDate cutoff = today.minusDays(LOOKBACK_DAYS);
                SharedPreferences.Editor cleanupEditor = prefs.edit();
                for (String k : prefs.getAll().keySet()) {
                    if (k.startsWith("entry_")) {
                        try {
                            LocalDate d = LocalDate.parse(k.substring(6));
                            if (d.isBefore(cutoff)) {
                                cleanupEditor.remove(k);
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
                cleanupEditor.apply();

                int cursorSiman = prefs.getInt("cursor_siman", 1);
                int cursorSeif = prefs.getInt("cursor_seif", 1);
                boolean changed = false;

                // Fill rolling window: today - 14 days through today + 30 days
                for (int offset = -LOOKBACK_DAYS; offset <= LOOKAHEAD_DAYS; offset++) {
                    LocalDate targetDate = today.plusDays(offset);
                    String entryKey = "entry_" + targetDate.toString();
                    String existing = prefs.getString(entryKey, null);
                    if (existing != null && existing.contains("\"live\":true")) {
                        continue;
                    }

                    PageChunkResult page = fetchNextPageChunk(cursorSiman, cursorSeif);
                    if (page != null && page.hebrewText != null && !page.hebrewText.isEmpty()) {
                        JSONObject obj = new JSONObject();
                        obj.put("rangeTag", page.rangeTag);
                        obj.put("title", page.referenceTitle);
                        obj.put("hebrew", page.hebrewText);
                        obj.put("english", page.englishText);
                        obj.put("live", true);

                        cursorSiman = page.nextSiman;
                        cursorSeif = page.nextSeif;

                        prefs.edit()
                                .putString(entryKey, obj.toString())
                                .putInt("cursor_siman", cursorSiman)
                                .putInt("cursor_seif", cursorSeif)
                                .apply();
                        changed = true;
                    } else {
                        // Stop network loop if offline or rate-limited; will resume next launch
                        break;
                    }
                }

                if (changed && onUpdatedCallback != null) {
                    onUpdatedCallback.run();
                }
            } catch (Exception ignored) {
            } finally {
                isSyncing = false;
            }
        });
    }

    private static class PageChunkResult {
        String rangeTag;
        String referenceTitle;
        String hebrewText;
        String englishText;
        int nextSiman;
        int nextSeif;
    }

    private static PageChunkResult fetchNextPageChunk(int startSiman, int startSeif) {
        int curSiman = startSiman;
        int curSeif = startSeif;

        StringBuilder heBuilder = new StringBuilder();
        StringBuilder enBuilder = new StringBuilder();
        int totalChars = 0;

        int firstSiman = curSiman;
        int firstSeif = curSeif;
        int lastSiman = curSiman;
        int lastSeif = curSeif;
        int seifimFetched = 0;

        while (totalChars < TARGET_PAGE_CHARS && seifimFetched < 15) {
            String[] seifData = fetchSingleSeifFromSefaria(curSiman, curSeif);
            if (seifData == null) {
                // Network error
                if (seifimFetched == 0) return null;
                break;
            }
            if ("END_OF_SIMAN".equals(seifData[0])) {
                curSiman++;
                if (curSiman > MAX_SIMAN) {
                    curSiman = 1;
                }
                curSeif = 1;
                continue;
            }

            String he = seifData[0];
            String en = seifData[1];

            if (heBuilder.length() > 0) heBuilder.append("\n\n");
            heBuilder.append("[").append(curSiman).append(":").append(curSeif).append("] ").append(he);

            if (enBuilder.length() > 0) enBuilder.append("\n\n");
            if (en != null && !en.isEmpty()) {
                enBuilder.append("[").append(curSiman).append(":").append(curSeif).append("] ").append(en);
            } else {
                enBuilder.append("[").append(curSiman).append(":").append(curSeif).append("] (Hebrew text above — English translation unavailable for this subsection.)");
            }

            lastSiman = curSiman;
            lastSeif = curSeif;
            seifimFetched++;
            totalChars += Math.max(he.length(), en != null ? en.length() : 0);

            curSeif++;
        }

        if (seifimFetched == 0) return null;

        String rangeTag;
        if (firstSiman == lastSiman) {
            if (firstSeif == lastSeif) {
                rangeTag = "Siman " + firstSiman + ":" + firstSeif;
            } else {
                rangeTag = "Siman " + firstSiman + ":" + firstSeif + "–" + lastSeif;
            }
        } else {
            rangeTag = "Siman " + firstSiman + ":" + firstSeif + " – " + lastSiman + ":" + lastSeif;
        }

        PageChunkResult res = new PageChunkResult();
        res.rangeTag = rangeTag;
        res.referenceTitle = "Mishnah Berurah — " + rangeTag;
        res.hebrewText = heBuilder.toString();
        res.englishText = enBuilder.toString();
        res.nextSiman = curSiman;
        res.nextSeif = curSeif;
        return res;
    }

    /**
     * Returns String[]{hebrew, english}, or String[]{"END_OF_SIMAN", ""} if subsection doesn't exist, or null on network error.
     */
    private static String[] fetchSingleSeifFromSefaria(int siman, int seif) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://www.sefaria.org/api/texts/Mishnah_Berurah." + siman + "." + seif + "?context=0");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(6000);

            int code = conn.getResponseCode();
            if (code == 404 || code == 400) {
                return new String[]{"END_OF_SIMAN", ""};
            }
            if (code != 200) return null;

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            JSONObject json = new JSONObject(sb.toString());
            if (json.has("error")) {
                return new String[]{"END_OF_SIMAN", ""};
            }

            String he = extractTextField(json, "he");
            String en = extractTextField(json, "text");

            if (he.isEmpty()) {
                return new String[]{"END_OF_SIMAN", ""};
            }
            return new String[]{he, en};
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String extractTextField(JSONObject json, String key) {
        if (!json.has(key)) return "";
        Object val = json.opt(key);
        if (val instanceof String) {
            return cleanHtml((String) val);
        } else if (val instanceof JSONArray) {
            JSONArray arr = (JSONArray) val;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < arr.length(); i++) {
                String item = cleanHtml(arr.optString(i, ""));
                if (!item.isEmpty()) {
                    if (sb.length() > 0) sb.append(" ");
                    sb.append(item);
                }
            }
            return sb.toString();
        }
        return "";
    }

    private static String cleanHtml(String raw) {
        if (raw == null) return "";
        return raw.replaceAll("<[^>]*>", "")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static DailyHalakha getBuiltInFallback(LocalDate date) {
        String[][] fallbackEntries = {
                {"Siman 1:1–4", "Mishnah Berurah — Siman 1:1–4 (Rising in the Morning)",
                        "[1:1] יִתְגַּבֵּר כָּאֲרִי לַעֲמוֹד בַּבֹּקֶר לַעֲבוֹדַת בּוֹרְאוֹ, שֶׁיְּהֵא הוּא מְעוֹרֵר הַשַּׁחַר. כְּתִיב שִׁוִּיתִי ה׳ לְנֶגְדִּי תָמִיד, זֶה כְּלָל גָּדוֹל בַּתּוֹרָה וּבְמַעֲלוֹת הַצַּדִּיקִים.",
                        "[1:1] One must strengthen oneself like a lion to rise early for the service of the Creator, awakening the dawn rather than letting the dawn awaken them. Keep awareness of Hashem's presence constantly before you in every action."},
                {"Siman 2:1–6", "Mishnah Berurah — Siman 2:1–6 (Dressing with Modesty)",
                        "[2:1] אַל יֹאמַר הִנְנִי בְּחַדְרֵי חֲדָרִים מִי רוֹאֵנִי, כִּי מְלֹא כָל הָאָרֶץ כְּבוֹדוֹ. יִלְבַּשׁ חֲלוּקוֹ תַּחַת הַסָּדִין כְּדֵי שֶׁלֹּא יִתְגַּלֶּה גּוּפוֹ.",
                        "[2:1] Even in private rooms, dress with modesty because Hashem's glory fills the entire earth. Put on undergarments beneath a sheet or cover so the body remains covered, and avoid walking four cubits with an uncovered head."},
                {"Siman 3:1–5", "Mishnah Berurah — Siman 3:1–5 (Bathroom Conduct & Asher Yatzar)",
                        "[3:1] יְהֵא צָנוּעַ בְּבֵית הַכִּסֵּא וְלֹא יְגַלֶּה עַצְמוֹ עַד שֶׁיֵּשֵׁב. לְאַחַר שֶׁיֵּצֵא וְיִרְחַץ יָדָיו יְבָרֵךְ אֲשֶׁר יָצַר בְּכַוָּנָה.",
                        "[3:1] Maintain modesty in the restroom and do not delay relieving oneself, as holding back violates Bal Teshaktzu. Afterward, wash hands thoroughly and recite the blessing of Asher Yatzar with focus and gratitude."},
                {"Siman 4:1–5", "Mishnah Berurah — Siman 4:1–5 (Morning Netilat Yadayim)",
                        "[4:1] יִרְחַץ יָדָיו שַׁחֲרִית מִכְּלִי ג׳ פְּעָמִים לְסֵרוּגִין כְּדֵי לְהַעֲבִיר רוּחַ רָעָה הַשּׁוֹרָה עַל הַיָּדַיִם קֹדֶם שֶׁיִּגַּע בְּפִיו וּבְעֵינָיו.",
                        "[4:1] Upon waking, wash both hands from a vessel three times alternately (right, left, right, left, right, left) to remove the morning impure spirit before touching the eyes, nose, mouth, or food."},
                {"Siman 6:1–4", "Mishnah Berurah — Siman 6:1–4 (Morning Blessings)",
                        "[6:1] יְבָרֵךְ בִּרְכוֹת הַשַּׁחַר כְּסִדְרָן, וְיִזָּהֵר לְכַוֵּן בְּכָל בְּרָכָה וּבְרָכָה עַל הַטּוֹבוֹת שֶׁהֵטִיב לָנוּ הַקָּדוֹשׁ בָּרוּךְ הוּא בְּכָל יוֹם.",
                        "[6:1] Recite Birkot HaShachar with concentration, thanking Hashem for restoring sight, movement, clothing, and strength each day. Pause briefly between blessings so someone nearby can answer Amen."},
                {"Siman 8:1–5", "Mishnah Berurah — Siman 8:1–5 (Laws of Tzitzit)",
                        "[8:1] קֹדֶם שֶׁיְּבָרֵךְ עַל הַטַּלִּית יְעַיֵּן בַּחוּטִין שֶׁלֹּא יִהְיוּ נִפְסָקִין, וְיַפְרִיד הַחוּטִין זוֹ מִזּוֹ, וִיבָרֵךְ מְעֻמָּד לְהִתְעַטֵּף בַּצִּיצִית.",
                        "[8:1] Before reciting the blessing over a Tallit, inspect the Tzitzit strings to ensure none are torn and separate tangled threads. Recite the blessing while standing and wrap the Tallit around the head and shoulders."},
                {"Siman 25:1–5", "Mishnah Berurah — Siman 25:1–5 (Putting on Tefillin)",
                        "[25:1] מִזְּמַן שֶׁיִּרְאֶה אֶת חֲבֵרוֹ הָרָגִיל עִמּוֹ בְּרִחוּק ד׳ אַמּוֹת וְיַכִּירֶנּוּ מַנִּיחַ תְּפִלִּין. מַנִּיחַ שֶׁל יָד תְּחִלָּה וְאַחַר כָּךְ שֶׁל רֹאשׁ.",
                        "[25:1] Tefillin may be donned once there is enough morning light to recognize a casual acquaintance at four cubits. Put on the arm Tefillin first while standing, then the head Tefillin without speaking in between."},
                {"Siman 47:1–5", "Mishnah Berurah — Siman 47:1–5 (Birkot HaTorah)",
                        "[47:1] צָרִיךְ לִזָּהֵר מְאֹד לְבָרֵךְ בִּרְכַּת הַתּוֹרָה קֹדֶם שֶׁיִּלְמַד אֲפִלּוּ פָּסוּק אֶחָד, וַאֲפִלּוּ אִם מַהְרְהֵר בְּדִבְרֵי תוֹרָה טוֹב לְבָרֵךְ תְּחִלָּה.",
                        "[47:1] Be scrupulous to recite Birkot HaTorah before studying or reciting even a single verse of Torah (including Pesukei D'Zimra). If one forgot before Shacharit, recite them immediately upon remembering."},
                {"Siman 51:1–6", "Mishnah Berurah — Siman 51:1–6 (Pesukei D'Zimra)",
                        "[51:1] יֹאמַר פְּסוּקֵי דְּזִמְרָה בְּנַחַת וּבְכַוָּנָה וְלֹא יְדַלֵּג תֵּבוֹת, וּבְמִזְמוֹר לְתוֹדָה יְכַוֵּן לְהוֹדוֹת לַה׳ עַל כָּל חֲסָדָיו.",
                        "[51:1] Recite Pesukei D'Zimra calmly and clearly without swallowing words, as these verses prepare the heart for prayer. Concentrate especially on Ashrei ('Poteach et Yadekha') and Mizmor LeTodah."},
                {"Siman 58:1–4", "Mishnah Berurah — Siman 58:1–4 (Time of Morning Kriat Shema)",
                        "[58:1] זְמַן קְרִיאַת שְׁמַע שֶׁל שַׁחֲרִית מִשֶּׁיַּכִּיר בֵּין תְּכֵלֶת לְלָבָן וְנִמְשָׁךְ עַד סוֹף ג׳ שָׁעוֹת זְמַנִּיּוֹת, וּמִצְוָה מִן הַמֻּבְחָר כְּוָתִיקִין.",
                        "[58:1] Morning Kriat Shema begins when one can distinguish between blue and white wool and lasts until three proportional hours after sunrise (Sof Zman Kriat Shema). The ideal practice (Vatikin) finishes Shema right at sunrise."},
                {"Siman 61:1–6", "Mishnah Berurah — Siman 61:1–6 (Reciting Shema with Precision)",
                        "[61:1] יִקְרָא קְרִיאַת שְׁמַע בְּכַוָּנָה בְּאֵימָה וּבְיִרְאָה, וִידַקְדֵּק בְּאוֹתִיּוֹתֶיהָ וְיַאֲרִיךְ בְּדָלֶ״ת שֶׁל אֶחָד כְּדֵי שֶׁיַּמְלִיכֵהוּ בַּשָּׁמַיִם וּבָאָרֶץ.",
                        "[61:1] Recite Shema with awe and precise pronunciation, pausing between words that share letters (such as 'Al Levavekha'). Extend the Dalet of 'Echad' while contemplating Hashem's sovereignty above, below, and in all four directions."},
                {"Siman 89:1–4", "Mishnah Berurah — Siman 89:1–4 (Time of Shacharit)",
                        "[89:1] זְמַן תְּפִלַּת הַשַּׁחַר מִצְוָתָהּ עִם הָנֵץ הַחַמָּה וְנִמְשֶׁכֶת עַד ד׳ שָׁעוֹת זְמַנִּיּוֹת. אָסוּר לֶאֱכֹל אוֹ לִשְׁתּוֹת קֹדֶם שֶׁיִּתְפַּלֵּל חוּץ מִמַּיִם.",
                        "[89:1] The optimal time for Shacharit is at sunrise, and it extends until four proportional hours of the day (Sof Zman Tefila). Eating or drinking anything other than plain water is prohibited before praying."},
                {"Siman 95:1–4", "Mishnah Berurah — Siman 95:1–4 (Posture & Focus in the Amidah)",
                        "[95:1] יְכַוֵּן רַגְלָיו זֶה אֵצֶל זֶה כְּאִלּוּ אֵינָן אֶלָּא אַחַת, וְיָכֹף רֹאשׁוֹ מְעַט וְעֵינָיו לְמַטָּה, וִיכַוֵּן בְּפֵרוּשׁ הַמִּלּוֹת.",
                        "[95:1] Stand with feet together like the angels, bow the head slightly with eyes lowered, and focus on the meaning of the words—especially in the first blessing (Avot), which is essential for the Amidah's validity."},
                {"Siman 232:1–3", "Mishnah Berurah — Siman 232:1–3 (Time of Mincha)",
                        "[232:1] זְמַן תְּפִלַּת הַמִּנְחָה מִשֶּׁיַּגִּיעַ ו׳ שָׁעוֹת וּמֶחֱצָה (מִנְחָה גְּדוֹלָה) וְנִמְשֶׁכֶת עַד הָעֶרֶב, וְיִזָּהֵר מְאֹד בִּתְפִלַּת הַמִּנְחָה שֶׁלֹּא יַעֲבֹר זְמַנָּהּ.",
                        "[232:1] Mincha begins at 6.5 proportional hours into the day (Mincha Gedola) and continues until sunset. Because people are busy with daily work in the afternoon, one should set a reminder so Mincha is never missed."}
        };

        long daysSinceEpoch = ChronoUnit.DAYS.between(LocalDate.of(2025, 1, 1), date);
        int idx = (int) Math.floorMod(daysSinceEpoch, fallbackEntries.length);
        String[] row = fallbackEntries[idx];
        return new DailyHalakha(date.toString(), row[0], row[1], row[2], row[3], false);
    }
}
