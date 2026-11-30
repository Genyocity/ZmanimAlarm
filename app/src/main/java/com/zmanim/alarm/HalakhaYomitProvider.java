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
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HalakhaYomitProvider {

    private static final String PREFS_NAME = "halakha_yomit_mb_page_cache";
    private static final int TOTAL_SIMANIM = 697;
    private static final int LOOKBACK_DAYS = 14;
    private static final int LOOKAHEAD_DAYS = 30;
    private static final int TARGET_PAGE_CHARS = 1800; // ~1 standard printed page of Mishnah Berurah

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static volatile boolean isSyncing = false;

    public static class DailyHalakha {
        public final LocalDate date;
        public final String title;
        public final String hebrewText;
        public final String englishSummary;
        public final boolean isFromLiveCache;

        public DailyHalakha(LocalDate date, String title, String hebrewText, String englishSummary, boolean isFromLiveCache) {
            this.date = date;
            this.title = title;
            this.hebrewText = hebrewText;
            this.englishSummary = englishSummary;
            this.isFromLiveCache = isFromLiveCache;
        }
    }

    public static DailyHalakha getForDate(Context context, LocalDate date) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String key = date.toString();

        String cachedTitle = prefs.getString(key + "_title", null);
        String cachedHe = prefs.getString(key + "_he", null);
        String cachedEn = prefs.getString(key + "_en", null);

        if (cachedTitle != null && cachedHe != null && cachedEn != null) {
            return new DailyHalakha(date, cachedTitle, cachedHe, cachedEn, true);
        }

        return getBuiltInFallback(date);
    }

    public static void ensureRollingCache(Context context, Runnable onUpdatedCallback) {
        if (isSyncing) return;
        isSyncing = true;

        final Context appCtx = context.getApplicationContext();
        executor.execute(() -> {
            try {
                SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
                LocalDate today = LocalDate.now();
                LocalDate earliestKeep = today.minusDays(LOOKBACK_DAYS);
                LocalDate latestKeep = today.plusDays(LOOKAHEAD_DAYS);

                // 1. Prune entries older than 14 days ago
                SharedPreferences.Editor pruneEditor = prefs.edit();
                for (String k : prefs.getAll().keySet()) {
                    if (k.endsWith("_title")) {
                        String dateStr = k.substring(0, k.length() - 6);
                        try {
                            LocalDate entryDate = LocalDate.parse(dateStr);
                            if (entryDate.isBefore(earliestKeep)) {
                                pruneEditor.remove(dateStr + "_title");
                                pruneEditor.remove(dateStr + "_he");
                                pruneEditor.remove(dateStr + "_en");
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }
                pruneEditor.apply();

                // 2. Ensure a starting cursor exists so days progress sequentially page-by-page
                if (!prefs.contains("cursor_siman")) {
                    prefs.edit()
                            .putInt("cursor_siman", 1)
                            .putInt("cursor_seif", 1)
                            .putString("cursor_next_date", earliestKeep.toString())
                            .apply();
                }

                // 3. Fill any missing dates from earliestKeep through today + 30 days in strict chronological order
                boolean updatedAny = false;
                for (LocalDate d = earliestKeep; !d.isAfter(latestKeep); d = d.plusDays(1)) {
                    String dateKey = d.toString();
                    if (prefs.contains(dateKey + "_title") && prefs.contains(dateKey + "_he")) {
                        continue;
                    }

                    int curSiman = prefs.getInt("cursor_siman", 1);
                    int curSeif = prefs.getInt("cursor_seif", 1);

                    PageResult page = fetchNextPageChunk(curSiman, curSeif);
                    if (page != null) {
                        prefs.edit()
                                .putString(dateKey + "_title", page.title)
                                .putString(dateKey + "_he", page.hebrewText)
                                .putString(dateKey + "_en", page.englishText)
                                .putInt("cursor_siman", page.nextSiman)
                                .putInt("cursor_seif", page.nextSeif)
                                .apply();
                        updatedAny = true;
                    } else {
                        // Network unavailable; stop loop and retry next time app opens
                        break;
                    }
                }

                if (updatedAny && onUpdatedCallback != null) {
                    onUpdatedCallback.run();
                }
            } finally {
                isSyncing = false;
            }
        });
    }

    private static class PageResult {
        final String title;
        final String hebrewText;
        final String englishText;
        final int nextSiman;
        final int nextSeif;

        PageResult(String title, String hebrewText, String englishText, int nextSiman, int nextSeif) {
            this.title = title;
            this.hebrewText = hebrewText;
            this.englishText = englishText;
            this.nextSiman = nextSiman;
            this.nextSeif = nextSeif;
        }
    }

    /**
     * Fetches whole Se'ifim (subsections) sequentially starting at (startSiman, startSeif)
     * until ~1 printed page (~1,800 characters) is accumulated, ending cleanly at a Se'if boundary.
     */
    private static PageResult fetchNextPageChunk(int startSiman, int startSeif) {
        int siman = startSiman;
        int seif = startSeif;
        int startSimanLabel = siman;
        int startSeifLabel = seif;
        int lastSimanLabel = siman;
        int lastSeifLabel = seif;

        StringBuilder heBuilder = new StringBuilder();
        StringBuilder enBuilder = new StringBuilder();
        int safetyRequests = 0;

        while (heBuilder.length() < TARGET_PAGE_CHARS && safetyRequests < 12) {
            safetyRequests++;
            SimanData data = fetchFullSiman(siman);
            if (data == null) {
                // Network error
                return heBuilder.length() > 0
                        ? buildPageResult(startSimanLabel, startSeifLabel, lastSimanLabel, lastSeifLabel, heBuilder, enBuilder, siman, seif)
                        : null;
            }

            if (data.heSeifim.length == 0 || seif > data.heSeifim.length) {
                // Move to next Siman
                siman = (siman >= TOTAL_SIMANIM) ? 1 : (siman + 1);
                seif = 1;
                continue;
            }

            while (seif <= data.heSeifim.length && heBuilder.length() < TARGET_PAGE_CHARS) {
                String heChunk = data.heSeifim[seif - 1];
                String enChunk = (seif - 1 < data.enSeifim.length) ? data.enSeifim[seif - 1] : "";

                if (!heChunk.isEmpty()) {
                    if (heBuilder.length() > 0) heBuilder.append("\n\n");
                    heBuilder.append("[").append(siman).append(":").append(seif).append("] ").append(heChunk);
                }
                if (!enChunk.isEmpty()) {
                    if (enBuilder.length() > 0) enBuilder.append("\n\n");
                    enBuilder.append("[").append(siman).append(":").append(seif).append("] ").append(enChunk);
                }

                lastSimanLabel = siman;
                lastSeifLabel = seif;
                seif++;
            }

            if (seif > data.heSeifim.length) {
                siman = (siman >= TOTAL_SIMANIM) ? 1 : (siman + 1);
                seif = 1;
            }
        }

        if (heBuilder.length() == 0) return null;
        return buildPageResult(startSimanLabel, startSeifLabel, lastSimanLabel, lastSeifLabel, heBuilder, enBuilder, siman, seif);
    }

    private static PageResult buildPageResult(int s1, int f1, int s2, int f2,
                                              StringBuilder he, StringBuilder en,
                                              int nextSiman, int nextSeif) {
        String rangeLabel;
        if (s1 == s2 && f1 == f2) {
            rangeLabel = "Siman " + s1 + ", Se'if " + f1;
        } else if (s1 == s2) {
            rangeLabel = "Siman " + s1 + ", Se'ifim " + f1 + "–" + f2;
        } else {
            rangeLabel = "Siman " + s1 + ":" + f1 + " – Siman " + s2 + ":" + f2;
        }
        String title = "Mishnah Berurah — " + rangeLabel;
        String enText = en.length() > 0
                ? en.toString()
                : "English translation for " + rangeLabel + " is not yet available on Sefaria; see the full Hebrew text above.";
        return new PageResult(title, he.toString(), enText, nextSiman, nextSeif);
    }

    private static class SimanData {
        final String[] heSeifim;
        final String[] enSeifim;

        SimanData(String[] heSeifim, String[] enSeifim) {
            this.heSeifim = heSeifim;
            this.enSeifim = enSeifim;
        }
    }

    private static SimanData fetchFullSiman(int siman) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL("https://www.sefaria.org/api/texts/Mishnah_Berurah." + siman + "?context=0&pad=0");
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "ZmanimAlarmAndroid/1.0");

            if (conn.getResponseCode() != 200) return null;

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();

            JSONObject json = new JSONObject(sb.toString());
            String[] heArr = extractSeifimArray(json.opt("he"));
            String[] enArr = extractSeifimArray(json.opt("text"));
            return new SimanData(heArr, enArr);
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String[] extractSeifimArray(Object node) {
        if (!(node instanceof JSONArray)) {
            if (node instanceof String) {
                String clean = cleanHtml((String) node);
                return clean.isEmpty() ? new String[0] : new String[]{clean};
            }
            return new String[0];
        }
        JSONArray arr = (JSONArray) node;
        String[] result = new String[arr.length()];
        for (int i = 0; i < arr.length(); i++) {
            Object item = arr.opt(i);
            StringBuilder seifText = new StringBuilder();
            flattenJsonText(item, seifText);
            result[i] = seifText.toString().trim();
        }
        return result;
    }

    private static void flattenJsonText(Object node, StringBuilder out) {
        if (node == null) return;
        if (node instanceof String) {
            String clean = cleanHtml((String) node);
            if (!clean.isEmpty()) {
                if (out.length() > 0) out.append(" ");
                out.append(clean);
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                flattenJsonText(arr.opt(i), out);
            }
        }
    }

    private static String cleanHtml(String raw) {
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
        int index = (int) (Math.abs(date.toEpochDay()) % 7);
        String[][] starterPages = {
                {"Mishnah Berurah — Siman 1, Se'ifim 1–4",
                        "[1:1] יִתְגַּבֵּר כָּאֲרִי לַעֲמוֹד בַּבֹּקֶר לַעֲבוֹדַת בּוֹרְאוֹ, שֶׁיְּהֵא הוּא מְעוֹרֵר הַשַּׁחַר. כְּתִיב שִׁוִּיתִי ה׳ לְנֶגְדִּי תָמִיד, זֶה כְּלָל גָּדוֹל בַּתּוֹרָה וּבְמַעֲלוֹת הַצַּדִּיקִים. [1:2] וְאַל יִתְבַּיֵּשׁ מִפְּנֵי בְּנֵי אָדָם הַמַּלְעִיגִים עָלָיו בַּעֲבוֹדַת ה׳. [1:3] טוֹב מְעַט תַּחֲנוּנִים בְּכַוָּנָה מֵהַרְבֵּה בְּלֹא כַוָּנָה.",
                        "[1:1] One must strengthen oneself like a lion to rise in the morning for the service of the Creator, awakening the dawn rather than letting the dawn awaken them. 'I have set Hashem before me always' is a foundational principle in Torah and the ascent of the righteous. [1:2] Do not feel embarrassed before people who mock your devotion to Hashem's service. [1:3] A smaller amount of supplication recited with genuine concentration is better than a large amount recited without focus. (Connect online once to sync the full page-by-page Mishnah Berurah cycle.)"},
                {"Mishnah Berurah — Siman 1, Se'ifim 5–9",
                        "[1:5] טוֹב לְהַקְדִּים לָקוּם קֹדֶם עַמּוּד הַשַּׁחַר כְּדֵי שֶׁיִּתְפַּלֵּל עִם הָנֵץ הַחַמָּה. [1:6] מִי שֶׁאֵינוֹ יָכוֹל לִלְמֹד הַרְבֵּה יִלְמַד עַל כָּל פָּנִים מְעַט בְּכָל יוֹם, כִּי אֶחָד הַמַּרְבֶּה וְאֶחָד הַמַּמְעִיט וּבִלְבַד שֶׁיְּכַוֵּן לִבּוֹ לַשָּׁמַיִם.",
                        "[1:5] It is praiseworthy to rise before dawn so one can prepare properly and pray with sunrise (Vatikin). [1:6] Someone who cannot study extensively should at least establish a fixed daily Torah study session, for whether one does much or little, what matters is directing the heart toward Heaven."},
                {"Mishnah Berurah — Siman 2, Se'ifim 1–6",
                        "[2:1] יִלְבַּשׁ חֲלוּקוֹ תַּחַת הַסָּדִין כְּדֵי שֶׁלֹּא יִתְגַּלֶּה גּוּפוֹ, וְאַל יֹאמַר הִנְנִי בְּחַדְרֵי חֲדָרִים מִי רוֹאֵנִי כִּי מְלֹא כָל הָאָרֶץ כְּבוֹדוֹ. [2:4] יְדַקְדֵּק לִנְעֹל מִנְעַל יָמִין תְּחִלָּה וְאַחַר כָּךְ שֶׁל שְׂמֹאל, וּבַחֲלִיצָה יַחֲלֹץ שֶׁל שְׂמֹאל תְּחִלָּה.",
                        "[2:1] Put on undergarments beneath a cover so the body is not uncovered, remembering that Hashem's glory fills the entire world even in private rooms. [2:4] Put on the right shoe first, then the left; tie the left first, then the right; and when removing shoes, take off the left first."},
                {"Mishnah Berurah — Siman 3, Se'ifim 1–17",
                        "[3:1] יְהֵא צָנוּעַ בְּבֵית הַכִּסֵּא וְלֹא יְגַלֶּה עַצְמוֹ עַד שֶׁיֵּשֵׁב. [3:14] אַל יַשְׁהֶה נְקָבָיו כְּלָל כִּי הַמַּשְׁהֶה נְקָבָיו עוֹבֵר מִשּׁוּם בַּל תְּשַׁקְּצוּ. [3:17] לְאַחַר שֶׁיֵּצֵא וְיִרְחַץ יָדָיו יְבָרֵךְ אֲשֶׁר יָצַר בְּכַוָּנָה.",
                        "[3:1] Act with modesty in the restroom and do not uncover yourself before sitting. [3:14] Never delay relieving oneself, as holding back violates 'Bal Teshaktzu' and harms health. [3:17] After exiting and washing hands, recite Asher Yatzar with focus and gratitude."},
                {"Mishnah Berurah — Siman 4, Se'ifim 1–6",
                        "[4:1] יִרְחַץ יָדָיו שַׁחֲרִית מִכְּלִי ג׳ פְּעָמִים לְסֵרוּגִין כְּדֵי לְהַעֲבִיר רוּחַ רָעָה הַשּׁוֹרָה עַל הַיָּדַיִם. [4:3] קֹדֶם נְטִילָה אַל יִגַּע בְּפִיו וּבְחָטְמוֹ וּבְעֵינָיו וּבְאָזְנָיו.",
                        "[4:1] Wash both hands upon waking from a vessel three times alternately (right, left, right, left, right, left) to remove the morning impure spirit. [4:3] Before washing, avoid touching the eyes, nose, mouth, ears, or food."},
                {"Mishnah Berurah — Siman 4, Se'ifim 7–15",
                        "[4:7] צָרִיךְ לִטֹּל כָּל הַיָּד עַד הַפֶּרֶק שֶׁל זְרוֹעַ, וְיָסִיר טַבְּעוֹתָיו קֹדֶם הַנְּטִילָה כְּדֵי שֶׁלֹּא יְהֵא חֲצִיצָה. [4:13] אֵין לִשְׁפֹּךְ מֵי נְטִילַת יָדַיִם שֶׁל שַׁחֲרִית בְּמָקוֹם שֶׁבְּנֵי אָדָם הוֹלְכִים.",
                        "[4:7] Wash the entire hand up to the wrist joint, removing rings beforehand so nothing blocks the water. [4:13] Do not pour morning Netilat Yadayim water where people walk."},
                {"Mishnah Berurah — Siman 6, Se'ifim 1–4",
                        "[6:1] יְבָרֵךְ בִּרְכוֹת הַשַּׁחַר כְּסִדְרָן, וְיִזָּהֵר לְכַוֵּן בְּכָל בְּרָכָה וּבְרָכָה עַל הַטּוֹבוֹת שֶׁהֵטִיב לָנוּ הַקָּדוֹשׁ בָּרוּךְ הוּא בְּכָל יוֹם.",
                        "[6:1] Recite Birkot HaShachar in order with concentration, thanking Hashem for restoring sight, movement, clothing, and daily strength, pausing slightly between blessings so others can answer Amen."}
        };
        String[] entry = starterPages[index];
        return new DailyHalakha(date, entry[0], entry[1], entry[2], false);
    }
}
