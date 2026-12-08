package org.telegram.messenger;

import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.text.TextPaint;
import android.util.SparseIntArray;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.widget.Toast;
import android.graphics.drawable.GradientDrawable;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.SQLite.SQLiteCursor;
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;
import org.telegram.ui.ActionBar.Theme;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * "Мёд" для Telegram: все фичи мода в одном месте.
 *  - удалённые собеседником сообщения остаются в чате и помечаются «удалено»
 *  - в меню скрепки: «Мёд» (ложка) и «Скотч»
 *  - мёд мажется на сообщения, скотч клеится на кружок, снял скотч - кружок исчезает
 *  - вместо «печатает…» показывается смешной «набираемый» текст
 *  - «Сохранить в Избранное» для любого сообщения (см. патч ChatActivity)
 *  - история изменений сообщений (стрелочка у сообщения -> было/стало), как для чужих, так и для своих
 *  - свои цвета для частей интерфейса (шапка, фоны, пузыри, текст)
 */
public class HoneyMod {

    public static final int TOOL_NONE = 0, TOOL_HONEY = 1, TOOL_TAPE = 2;
    public static final int BUTTON_HONEY = 201, BUTTON_TAPE = 202, BUTTON_TRIM = 203;

    /** Выключатели. Меняются на экране «Настройки мода» (хранятся в prefs "honeymod"). */
    public static boolean keepDeleted = true;
    public static boolean funnyTyping = true;

    /** Как помечать удалённые: 0 рамка+метка, 1 метка, 2 рамка, 3 затемнение+метка, 4 никак. */
    public static int deletedMode = 0;
    /** Текст метки на удалённых сообщениях. */
    public static String deletedLabel = "удалено";

    /** Декоративный «подарок»: анимация/стикер с явной подписью, что это не настоящий платный подарок. */
    public static boolean fakeGiftHideLabelForMe = false;

    /** Одноразовые сообщения (с огоньком): показывать как обычные и не давать им «сгореть». */
    public static boolean keepOnce = true;
    /** Как помечать одноразовые: 0 никак, 1 метка, 2 рамка и метка, 3 огонёк. */
    public static int onceMode = 1;
    public static String onceLabel = "одноразовое";
    public static final String[] ONCE_MODES = {"Не помечать (как обычное)", "Только метка", "Рамка и метка", "Огонёк"};
    /** id сообщений-одноразовок, которые мы уже видели (запрос «прочитано» для них не уходит на сервер). */
    private static final Set<Integer> onceIds = java.util.Collections.synchronizedSet(new HashSet<Integer>());
    private static final Paint oncePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint onceBadge = new Paint(Paint.ANTI_ALIAS_FLAG);

    static {
        oncePaint.setColor(0xFFF26A1B);
        oncePaint.setStyle(Paint.Style.STROKE);
        oncePaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{10f, 8f}, 0f));
        onceBadge.setColor(0xFFF26A1B);
    }

    /** Сообщение с таймером самоуничтожения или «посмотреть один раз» (не секретный чат). */
    public static boolean isOnceLike(MessageObject m) {
        if (m == null || m.messageOwner == null || m.messageOwner.media == null) return false;
        if (m.messageOwner instanceof TLRPC.TL_message_secret) return false;
        return m.messageOwner.media.ttl_seconds != 0;
    }

    /** Вызывается из isSecretMedia() и похожих методов MessageObject: true - вести себя как обычное сообщение. */
    public static boolean looksNormal(MessageObject m) {
        ensureLoaded();
        if (!keepOnce || !isOnceLike(m)) return false;
        onceIds.add(m.getId());
        return true;
    }

    /** Вызывается из MessagesController.markMessageContentAsRead: true - не помечать прочитанным (иначе сообщение сгорит). */
    public static boolean skipOnceRead(MessageObject m) {
        ensureLoaded();
        return keepOnce && isOnceLike(m);
    }

    /** Убирает одноразовые id из запроса «прочитано». true - запрос стал пустым, слать нечего. */
    private static boolean filterOnceReads(TLObject o) {
        if (onceIds.isEmpty() || !(o instanceof TLRPC.TL_messages_readMessageContents)) return false;
        ArrayList<Integer> ids = ((TLRPC.TL_messages_readMessageContents) o).id;
        if (ids == null || ids.isEmpty()) return false;
        boolean removed = false;
        for (int i = ids.size() - 1; i >= 0; i--) {
            if (onceIds.contains(ids.get(i))) {
                ids.remove(i);
                removed = true;
            }
        }
        return removed && ids.isEmpty();
    }

    private static void drawOnce(Canvas c, int l, int t, int r, int b, float ix, float iy, float iw, float ih) {
        int mode = onceMode;
        if (mode == 0) return;
        float L, T, R, B;
        if (r > l && b > t) {
            L = l; T = t; R = r; B = b;
        } else if (iw > 0) {
            L = ix; T = iy; R = ix + iw; B = iy + ih;
        } else {
            return;
        }
        if (mode == 3) {
            drawFlame(c, L + dp(16), T + dp(16), dp(9), false);
            return;
        }
        if (mode == 2) {
            oncePaint.setStrokeWidth(dp(1));
            rect.set(L + dp(1), T + dp(1), R - dp(1), B - dp(1));
            c.drawRoundRect(rect, dp(14), dp(14), oncePaint);
        }
        badgeText.setTextSize(dp(10));
        String s = onceLabel == null || onceLabel.isEmpty() ? "одноразовое" : onceLabel;
        float w = badgeText.measureText(s);
        float px = dp(5), py = dp(2);
        float x = L + dp(6);
        float y = T + dp(4);
        rect.set(x, y, x + w + px * 2, y + dp(10) + py * 2);
        c.drawRoundRect(rect, dp(6), dp(6), onceBadge);
        c.drawText(s, x + px, y + dp(10) + py - dp(1.5f), badgeText);
    }

    public static int tool = TOOL_NONE;
    private static long toolUntil = 0;

    private static final String PREFS = "honeymod";
    private static Set<String> honey, taped, deleted;

    // ---------------------------------------------------------------- storage

    private static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private static synchronized void load() {
        if (honey != null) return;
        SharedPreferences p = prefs();
        honey = new HashSet<>(p.getStringSet("honey", new HashSet<String>()));
        taped = new HashSet<>(p.getStringSet("taped", new HashSet<String>()));
        deleted = new HashSet<>(p.getStringSet("deleted", new HashSet<String>()));
    }

    private static void save(String name, Set<String> set) {
        prefs().edit().putStringSet(name, new HashSet<>(set)).apply();
    }

    private static String key(MessageObject m) {
        return m.getDialogId() + "_" + m.getId();
    }

    public static synchronized boolean isHoney(MessageObject m) {
        load();
        return honey.contains(key(m));
    }

    public static synchronized boolean isTaped(MessageObject m) {
        load();
        return taped.contains(key(m));
    }

    public static synchronized boolean isDeleted(MessageObject m) {
        load();
        return deleted.contains(key(m)) || deleted.contains("0_" + m.getId());
    }

    private static synchronized void setTape(MessageObject m, boolean on) {
        load();
        if (on) taped.add(key(m)); else taped.remove(key(m));
        save("taped", taped);
    }

    private static synchronized void addHoney(MessageObject m) {
        load();
        honey.add(key(m));
        save("honey", honey);
    }

    /** Вызывается из MessagesController вместо настоящего удаления. dialogKey: 0 для личек и обычных групп. */
    public static synchronized void markDeleted(long dialogKey, ArrayList<Integer> ids) {
        load();
        for (int i = 0; i < ids.size(); i++) {
            deleted.add(dialogKey + "_" + ids.get(i));
        }
        save("deleted", deleted);
    }

    // ---------------------------------------------------------------- typing

    private static final String[] TYPING = {
            "набирает: «ну ты где, я жду»",
            "набирает: «блин, хотел другое»",
            "набирает: «не буду отправлять»",
            "набирает: «кто съел весь мёд?»",
            "набирает: «ты видишь, что я пишу?»",
            "набирает: «ааа, ложка в мёде»"
    };

    public static String typingText(String original) {
        if (!funnyTyping) return original;
        int i = (int) ((System.currentTimeMillis() / 2500L) % TYPING.length);
        return TYPING[i];
    }

    // ---------------------------------------------------------------- tools

    public static void selectTool(int buttonId) {
        tool = buttonId == BUTTON_HONEY ? TOOL_HONEY : TOOL_TAPE;
        toolUntil = System.currentTimeMillis() + 30000L;
        toast(tool == TOOL_HONEY
                ? "Ложка с мёдом: нажимай на сообщения (30 секунд)"
                : "Скотч: нажми на кружок, чтобы заклеить");
    }

    private static void toast(String s) {
        Toast.makeText(ApplicationLoader.applicationContext, s, Toast.LENGTH_SHORT).show();
    }

    /**
     * Вызывается в начале ChatMessageCell.onTouchEvent.
     * Возвращает true, если касание обработано модом.
     */
    public static boolean onCellTouch(MotionEvent e, MessageObject m, float ix, float iy, float iw, float ih) {
        if (m == null) return false;
        boolean toolOn = tool != TOOL_NONE && System.currentTimeMillis() < toolUntil;
        if (!toolOn) {
            tool = TOOL_NONE;
            if (m.isRoundVideo() && isTaped(m)) {
                boolean inside = e.getX() >= ix && e.getX() <= ix + iw && e.getY() >= iy && e.getY() <= iy + ih;
                if (inside) {
                    if (e.getAction() == MotionEvent.ACTION_UP) {
                        peelAndHide(m);
                    }
                    return true;
                }
            }
            return false;
        }
        if (e.getAction() == MotionEvent.ACTION_UP) {
            if (tool == TOOL_HONEY) {
                if (m.isRoundVideo()) {
                    toast("Мёд мажется на сообщения, не на кружки");
                } else {
                    addHoney(m);
                }
            } else if (tool == TOOL_TAPE) {
                if (!m.isRoundVideo()) {
                    toast("Скотч клеится только на кружок");
                } else {
                    setTape(m, true);
                    tool = TOOL_NONE;
                    toast("Заклеено. Снимешь скотч - кружок исчезнет");
                }
            }
        }
        return true;
    }

    /** Снять скотч: кружок пропадает из переписки на этом устройстве (на сервере остаётся). */
    private static void peelAndHide(MessageObject m) {
        setTape(m, false);
        ArrayList<Integer> ids = new ArrayList<>();
        ids.add(m.getId());
        MessagesController.getInstance(UserConfig.selectedAccount)
                .deleteMessages(ids, null, null, m.getDialogId(), 0, false, 0, true);
        toast("Скотч снят, кружок исчез");
    }

    // ---------------------------------------------------------------- drawing

    private static final Paint honeyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint dripPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint tapePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint tapeEdge = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint flamePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint badgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint badgeText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint dashPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final RectF rect = new RectF();
    private static final Path path = new Path();

    static {
        dripPaint.setColor(0xFFC98512);
        tapePaint.setColor(0xCCF2E4A8);
        tapeEdge.setColor(0xCCBEAA5A);
        tapeEdge.setStyle(Paint.Style.STROKE);
        badgePaint.setColor(0xFFD9534F);
        badgeText.setColor(0xFFFFFFFF);
        badgeText.setFakeBoldText(true);
        dashPaint.setColor(0xFFD9534F);
        dashPaint.setStyle(Paint.Style.STROKE);
        dashPaint.setPathEffect(new android.graphics.DashPathEffect(new float[]{10f, 8f}, 0f));
    }

    private static int dp(float v) {
        return AndroidUtilities.dp(v);
    }

    /** Вызывается из ChatMessageCell.draw. Все координаты в системе ячейки. */
    public static void drawOverlays(Canvas c, MessageObject m, int bl, int bt, int br, int bb,
                                    float ix, float iy, float iw, float ih) {
        if (m == null) return;
        if (br > bl && bb > bt && isHoney(m)) {
            drawHoney(c, bl, bt, br, bb, m.getId());
        }
        if (m.isRoundVideo() && iw > 0) {
            boolean t = isTaped(m);
            drawFlame(c, ix + iw - dp(16), iy + dp(16), dp(11), t);
            if (t) drawTape(c, ix + iw / 2f, iy + ih / 2f, iw * 1.25f);
        }
        if (keepDeleted && br > bl && isDeleted(m)) {
            drawDeleted(c, bl, bt, br, bb);
        }
        if (keepOnce && isOnceLike(m)) {
            onceIds.add(m.getId());
            drawOnce(c, bl, bt, br, bb, ix, iy, iw, ih);
        }
    }

    private static void drawHoney(Canvas c, int l, int t, int r, int b, int seed) {
        honeyPaint.setShader(new LinearGradient(0, t, 0, b, 0xAAEAA418, 0x55EAA418, Shader.TileMode.CLAMP));
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, dp(14), dp(14), honeyPaint);
        // капли стекают от верхнего края внутрь пузыря
        Random rnd = new Random(seed);
        int n = 3 + rnd.nextInt(3);
        float width = r - l;
        for (int i = 0; i < n; i++) {
            float x = l + width * (0.08f + 0.84f * rnd.nextFloat());
            float w = dp(4 + rnd.nextInt(4));
            float h = Math.min(dp(8 + rnd.nextInt(26)), (b - t) * 0.8f);
            rect.set(x - w / 2f, t, x + w / 2f, t + h);
            c.drawRoundRect(rect, w / 2f, w / 2f, dripPaint);
            c.drawCircle(x, t + h, w * 0.75f, dripPaint);
        }
    }

    private static void drawTape(Canvas c, float cx, float cy, float len) {
        c.save();
        c.rotate(-17f, cx, cy);
        rect.set(cx - len / 2f, cy - dp(13), cx + len / 2f, cy + dp(13));
        c.drawRect(rect, tapePaint);
        tapeEdge.setStrokeWidth(dp(1));
        c.drawLine(rect.left, rect.top, rect.right, rect.top, tapeEdge);
        c.drawLine(rect.left, rect.bottom, rect.right, rect.bottom, tapeEdge);
        c.restore();
    }

    private static void drawFlame(Canvas c, float x, float y, float r, boolean gray) {
        badgePaint.setColor(0xFFFFFFFF);
        c.drawCircle(x, y, r * 1.5f, badgePaint);
        badgePaint.setColor(0xFFD9534F);
        flamePaint.setColor(gray ? 0xFF9AA5AF : 0xFFF26A1B);
        path.reset();
        path.moveTo(x, y - r);
        path.cubicTo(x + r * 0.2f, y - r * 0.4f, x + r * 0.9f, y, x + r * 0.7f, y + r * 0.6f);
        path.cubicTo(x + r * 0.5f, y + r, x - r * 0.5f, y + r, x - r * 0.7f, y + r * 0.6f);
        path.cubicTo(x - r * 0.9f, y, x - r * 0.2f, y - r * 0.4f, x, y - r);
        path.close();
        c.drawPath(path, flamePaint);
        if (!gray) {
            flamePaint.setColor(0xFFFFD36B);
            c.drawCircle(x, y + r * 0.45f, r * 0.35f, flamePaint);
        }
    }

    public static final String[] DELETED_MODES = {
            "Рамка и метка", "Только метка", "Только рамка", "Затемнение и метка", "Не помечать"
    };

    private static void drawDeleted(Canvas c, int l, int t, int r, int b) {
        int mode = deletedMode;
        if (mode == 4) return;
        if (mode == 3) {
            honeyPaint.setShader(null);
            honeyPaint.setColor(0x66808080);
            rect.set(l, t, r, b);
            c.drawRoundRect(rect, dp(14), dp(14), honeyPaint);
        }
        if (mode == 0 || mode == 2) {
            dashPaint.setStrokeWidth(dp(1));
            rect.set(l + dp(1), t + dp(1), r - dp(1), b - dp(1));
            c.drawRoundRect(rect, dp(14), dp(14), dashPaint);
        }
        if (mode == 2) return;
        badgeText.setTextSize(dp(10));
        String s = deletedLabel == null || deletedLabel.isEmpty() ? "удалено" : deletedLabel;
        float w = badgeText.measureText(s);
        float px = dp(5), py = dp(2);
        float x = r - w - px * 2 - dp(6);
        float y = t + dp(4);
        rect.set(x, y, x + w + px * 2, y + dp(10) + py * 2);
        c.drawRoundRect(rect, dp(6), dp(6), badgePaint);
        c.drawText(s, x + px, y + dp(10) + py - dp(1.5f), badgeText);
    }

    // ============================================================ настройки мода

    /** Режим призрака. */
    public static boolean ghostRead, ghostTyping, ghostOnline, ghostStories;

    /** Цвет акцента (0 = не задан). */
    public static int accentColor;

    /** Шрифт: "" = по умолчанию, "sys:<семейство>" = системный, "file" = свой файл. */
    public static String fontMode = "";

    private static final String FONT_FILE = "honey_font.ttf";
    private static volatile boolean settingsLoaded;
    private static volatile SparseIntArray accentOverrides = new SparseIntArray();
    private static Typeface fontRegular, fontBold, fontItalic, fontBoldItalic;

    public static void ensureLoaded() {
        if (settingsLoaded) return;
        synchronized (HoneyMod.class) {
            if (settingsLoaded) return;
            SharedPreferences p = prefs();
            keepDeleted = p.getBoolean("keepDeleted", true);
            funnyTyping = p.getBoolean("funnyTyping", true);
            deletedMode = p.getInt("deletedMode", 0);
            deletedLabel = p.getString("deletedLabel", "удалено");
            fakeGiftHideLabelForMe = p.getBoolean("fakeGiftHideLabelForMe", false);
            keepOnce = p.getBoolean("keepOnce", true);
            onceMode = p.getInt("onceMode", 1);
            onceLabel = p.getString("onceLabel", "одноразовое");
            editHistory = p.getBoolean("editHistory", true);
            for (int ri = 0; ri < ROLE_IDS.length; ri++) roleColors[ri] = p.getInt("role_" + ROLE_IDS[ri], 0);
            ghostRead = p.getBoolean("ghostRead", false);
            ghostTyping = p.getBoolean("ghostTyping", false);
            ghostOnline = p.getBoolean("ghostOnline", false);
            ghostStories = p.getBoolean("ghostStories", false);
            accentColor = p.getInt("accentColor", 0);
            fontMode = p.getString("fontMode", "");
            buildFonts();
            rebuildAccent();
            settingsLoaded = true;
        }
    }

    public static void setDeletedMode(int mode) {
        ensureLoaded();
        deletedMode = mode;
        prefs().edit().putInt("deletedMode", mode).apply();
    }

    public static void setDeletedLabel(String label) {
        ensureLoaded();
        deletedLabel = label == null || label.trim().isEmpty() ? "удалено" : label.trim();
        prefs().edit().putString("deletedLabel", deletedLabel).apply();
    }

    public static void setOnceMode(int mode) {
        ensureLoaded();
        onceMode = mode;
        prefs().edit().putInt("onceMode", mode).apply();
    }

    public static void setOnceLabel(String label) {
        ensureLoaded();
        onceLabel = label == null || label.trim().isEmpty() ? "одноразовое" : label.trim();
        prefs().edit().putString("onceLabel", onceLabel).apply();
    }

    public static void setFlag(String name, boolean value) {
        ensureLoaded();
        switch (name) {
            case "keepDeleted": keepDeleted = value; break;
            case "funnyTyping": funnyTyping = value; break;
            case "keepOnce": keepOnce = value; break;
            case "fakeGiftHideLabelForMe": fakeGiftHideLabelForMe = value; break;
            case "editHistory": editHistory = value; break;
            case "ghostRead": ghostRead = value; break;
            case "ghostTyping": ghostTyping = value; break;
            case "ghostOnline": ghostOnline = value; break;
            case "ghostStories": ghostStories = value; break;
            default: return;
        }
        prefs().edit().putBoolean(name, value).apply();
    }

    public static boolean getFlag(String name) {
        ensureLoaded();
        switch (name) {
            case "keepDeleted": return keepDeleted;
            case "funnyTyping": return funnyTyping;
            case "keepOnce": return keepOnce;
            case "fakeGiftHideLabelForMe": return fakeGiftHideLabelForMe;
            case "editHistory": return editHistory;
            case "ghostRead": return ghostRead;
            case "ghostTyping": return ghostTyping;
            case "ghostOnline": return ghostOnline;
            case "ghostStories": return ghostStories;
            default: return false;
        }
    }

    // ---------------------------------------------------------------- режим призрака

    /** true, если запрос нельзя отправлять на сервер (вызывается из ConnectionsManager). */
    public static boolean ghostBlocks(TLObject o) {
        ensureLoaded();
        if (keepOnce && filterOnceReads(o)) {
            return true;
        }
        if (ghostRead && (o instanceof TLRPC.TL_messages_readHistory
                || o instanceof TLRPC.TL_channels_readHistory
                || o instanceof TLRPC.TL_messages_readMessageContents
                || o instanceof TLRPC.TL_channels_readMessageContents
                || o instanceof TLRPC.TL_messages_readEncryptedHistory)) {
            return true;
        }
        if (ghostTyping && (o instanceof TLRPC.TL_messages_setTyping
                || o instanceof TLRPC.TL_messages_setEncryptedTyping)) {
            return true;
        }
        if (ghostOnline && o instanceof TLRPC.TL_account_updateStatus) {
            return true;
        }
        if (ghostStories && (o instanceof TL_stories.TL_stories_readStories
                || o instanceof TL_stories.TL_stories_incrementStoryViews)) {
            return true;
        }
        return false;
    }

    /**
     * Ответ-пустышка для заблокированного запроса. Колбэки Telegram ждут ответ
     * (иначе зависнут флаги и «отложенные задачи»), поэтому отвечаем сами.
     * Для messages.read* нужен affectedMessages с текущим pts и pts_count = 0 -
     * тогда processNewDifferenceParams ничего не меняет и не запускает getDifference.
     */
    public static TLObject ghostFakeResponse(int account, TLObject request) {
        if (request instanceof TLRPC.TL_messages_readHistory || request instanceof TLRPC.TL_messages_readMessageContents) {
            TLRPC.TL_messages_affectedMessages res = new TLRPC.TL_messages_affectedMessages();
            res.pts = MessagesStorage.getInstance(account).getLastPtsValue();
            res.pts_count = 0;
            return res;
        }
        return null;
    }

    // ---------------------------------------------------------------- цвет акцента

    public static void setAccent(int color) {
        ensureLoaded();
        accentColor = color;
        prefs().edit().putInt("accentColor", color).apply();
        rebuildAccent();
        Theme.refreshThemeColors();
    }

    /** 0 - значит «не переопределяем». Вызывается из Theme.getColor, поэтому быстро. */
    public static int colorOverride(int key) {
        if (!settingsLoaded) ensureLoaded();
        return accentOverrides.get(key, 0);
    }

    public static void rebuildAccent() {
        SparseIntArray m = new SparseIntArray();
        if (accentColor != 0) {
            int a = accentColor | 0xFF000000;
            boolean dark = false;
            try {
                dark = Theme.isCurrentThemeDark();
            } catch (Throwable ignore) {
            }
            int pressed = blend(a, Color.BLACK, 0.15f);
            int bubble = dark ? blend(a, Color.BLACK, 0.45f) : blend(a, Color.WHITE, 0.78f);
            int bubbleSel = dark ? blend(a, Color.BLACK, 0.35f) : blend(a, Color.WHITE, 0.68f);
            // ссылки, кнопки, заголовки, переключатели
            m.put(Theme.key_windowBackgroundWhiteBlueText, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText2, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText3, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText4, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText5, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText6, a);
            m.put(Theme.key_windowBackgroundWhiteBlueText7, a);
            m.put(Theme.key_windowBackgroundWhiteBlueHeader, a);
            m.put(Theme.key_windowBackgroundWhiteBlueButton, a);
            m.put(Theme.key_windowBackgroundWhiteBlueIcon, a);
            m.put(Theme.key_dialogTextBlue, a);
            m.put(Theme.key_dialogTextBlue2, a);
            m.put(Theme.key_dialogButton, a);
            m.put(Theme.key_switchTrackChecked, a);
            m.put(Theme.key_switchTrackBlueChecked, a);
            m.put(Theme.key_switch2TrackChecked, a);
            m.put(Theme.key_checkbox, a);
            m.put(Theme.key_featuredStickers_addButton, a);
            // кнопка «новый чат» и счётчик непрочитанных
            m.put(Theme.key_chats_actionBackground, a);
            m.put(Theme.key_chats_actionPressedBackground, pressed);
            m.put(Theme.key_chats_unreadCounter, a);
            // ссылки во входящих и исходящий пузырь
            m.put(Theme.key_chat_messageLinkIn, a);
            m.put(Theme.key_chat_outBubble, bubble);
            m.put(Theme.key_chat_outBubbleSelected, bubbleSel);
        }
        applyRoles(m);
        accentOverrides = m;
    }

    private static int blend(int c1, int c2, float ratio) {
        return androidx.core.graphics.ColorUtils.blendARGB(c1, c2, ratio);
    }

    // ---------------------------------------------------------------- шрифты

    public static String fontTitle() {
        ensureLoaded();
        if (fontMode.startsWith("sys:")) return fontMode.substring(4);
        if (fontMode.equals("file")) return "Свой файл";
        return "По умолчанию";
    }

    public static void setSystemFont(String family) {
        ensureLoaded();
        fontMode = family == null ? "" : "sys:" + family;
        prefs().edit().putString("fontMode", fontMode).apply();
        buildFonts();
    }

    /** Копирует выбранный пользователем .ttf/.otf в приватную папку приложения. false - файл не шрифт. */
    public static boolean setFontFromUri(Uri uri) {
        ensureLoaded();
        File out = new File(ApplicationLoader.applicationContext.getFilesDir(), FONT_FILE);
        try (InputStream in = ApplicationLoader.applicationContext.getContentResolver().openInputStream(uri);
             FileOutputStream fos = new FileOutputStream(out)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) fos.write(buf, 0, n);
        } catch (Throwable t) {
            return false;
        }
        try {
            Typeface.createFromFile(out); // бросит исключение, если это не шрифт
        } catch (Throwable t) {
            out.delete();
            return false;
        }
        fontMode = "file";
        prefs().edit().putString("fontMode", fontMode).apply();
        buildFonts();
        return true;
    }

    private static void buildFonts() {
        fontRegular = fontBold = fontItalic = fontBoldItalic = null;
        try {
            Typeface base = null;
            if (fontMode.startsWith("sys:")) {
                base = Typeface.create(fontMode.substring(4), Typeface.NORMAL);
            } else if (fontMode.equals("file")) {
                File f = new File(ApplicationLoader.applicationContext.getFilesDir(), FONT_FILE);
                if (f.exists()) base = Typeface.createFromFile(f);
            }
            if (base != null) {
                fontRegular = base;
                fontBold = Typeface.create(base, Typeface.BOLD);
                fontItalic = Typeface.create(base, Typeface.ITALIC);
                fontBoldItalic = Typeface.create(base, Typeface.BOLD_ITALIC);
            }
        } catch (Throwable t) {
            fontRegular = fontBold = fontItalic = fontBoldItalic = null;
        }
    }

    /** Вызывается из AndroidUtilities.getTypeface. null - оставить шрифт Telegram. */
    public static Typeface fontFor(String assetPath) {
        ensureLoaded();
        if (fontRegular == null || assetPath == null) return null;
        // моноширинные (код) и декоративные не трогаем
        if (assetPath.contains("mono") || assetPath.contains("courier") || assetPath.contains("mw_bold")) return null;
        boolean bold = assetPath.contains("medium") || assetPath.contains("bold");
        boolean italic = assetPath.contains("italic");
        if (bold && italic) return fontBoldItalic;
        if (bold) return fontBold;
        if (italic) return fontItalic;
        return fontRegular;
    }

    /** Вызывается из Theme.applyChatTheme: шрифт текста сообщений. */
    public static void applyChatFont(TextPaint paint) {
        ensureLoaded();
        rebuildAccent();
        if (paint != null && fontRegular != null) {
            paint.setTypeface(fontRegular);
        }
    }

    // ============================================================ декоративный «подарок»

    /**
     * Подпись «fake gift» под декоративным подарком. isOwnMessage — моё это сообщение или
     * входящее от собеседника (подпись можно спрятать только на СВОЁМ экране и только если
     * сообщение моё: у получателя подпись всегда показывается, это не прячется никаким
     * переключателем).
     */
    public static boolean shouldDrawFakeGiftLabel(MessageObject m) {
        ensureLoaded();
        if (m == null) return true;
        if (!m.isOutOwner()) return true; // чужое сообщение: подпись видна всегда
        return !fakeGiftHideLabelForMe; // своё сообщение: прячем только локально, по желанию
    }

    private static final Paint fakeGiftLabelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    static {
        fakeGiftLabelPaint.setColor(0x99808080);
        fakeGiftLabelPaint.setTextSize(dp(10));
    }

    /** Вызывается в конце отрисовки ячейки декоративного подарка, под анимацией/стикером. */
    public static void drawFakeGiftLabel(Canvas c, MessageObject m, float cx, float labelY) {
        if (!shouldDrawFakeGiftLabel(m)) return;
        String s = "fake gift";
        float w = fakeGiftLabelPaint.measureText(s);
        c.drawText(s, cx - w / 2f, labelY, fakeGiftLabelPaint);
    }

    // ============================================================ обрезка аудио

    /**
     * Вырезает кусок [fromMs, toMs) из аудиофайла без перекодирования (копия дорожек через
     * MediaExtractor/MediaMuxer). Режет по ближайшим ключевым кадрам, поэтому границы могут
     * сдвинуться на доли секунды — это ограничение формата, не баг. НЕ проверено на реальном
     * устройстве (нет Android для тестов), сигнатура метода отправки файла в этой версии
     * исходников тоже не проверена.
     */
    public static File trimAudio(String srcPath, long fromMs, long toMs) {
        MediaExtractor extractor = new MediaExtractor();
        MediaMuxer muxer = null;
        try {
            extractor.setDataSource(srcPath);
            int trackCount = extractor.getTrackCount();
            int audioTrack = -1;
            MediaFormat format = null;
            for (int i = 0; i < trackCount; i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    audioTrack = i;
                    format = f;
                    break;
                }
            }
            if (audioTrack < 0 || format == null) return null;
            extractor.selectTrack(audioTrack);

            File out = new File(ApplicationLoader.applicationContext.getCacheDir(), "honey_trim_" + System.currentTimeMillis() + ".m4a");
            muxer = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int outTrack = muxer.addTrack(format);
            muxer.start();

            extractor.seekTo(fromMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate(1024 * 1024);
            android.media.MediaCodec.BufferInfo info = new android.media.MediaCodec.BufferInfo();
            long startPts = -1;
            while (true) {
                int size = extractor.readSampleData(buffer, 0);
                if (size < 0) break;
                long pts = extractor.getSampleTime();
                if (pts / 1000 >= toMs) break;
                if (startPts < 0) startPts = pts;
                info.offset = 0;
                info.size = size;
                info.presentationTimeUs = pts - startPts;
                info.flags = extractor.getSampleFlags();
                muxer.writeSampleData(outTrack, buffer, info);
                extractor.advance();
            }
            return out;
        } catch (Throwable t) {
            return null;
        } finally {
            try { extractor.release(); } catch (Throwable ignore) {}
            if (muxer != null) {
                try { muxer.stop(); } catch (Throwable ignore) {}
                try { muxer.release(); } catch (Throwable ignore) {}
            }
        }
    }

    /** Открывает диалог «от / до» и зовёт onDone(обрезанный файл) в фоновом потоке. */
    public static void showTrimDialog(Context ctx, String srcPath, java.util.function.Consumer<File> onDone) {
        android.widget.LinearLayout root = new android.widget.LinearLayout(ctx);
        root.setOrientation(android.widget.LinearLayout.VERTICAL);
        int pad = dp(20);
        root.setPadding(pad, dp(8), pad, 0);

        android.widget.EditText from = new android.widget.EditText(ctx);
        from.setHint("Начало, мм:сс (например 0:05)");
        android.widget.EditText to = new android.widget.EditText(ctx);
        to.setHint("Конец, мм:сс (например 0:30)");
        root.addView(from);
        root.addView(to);

        Theme.ResourcesProvider rp = null;
        org.telegram.ui.ActionBar.AlertDialog.Builder b = new org.telegram.ui.ActionBar.AlertDialog.Builder(ctx);
        b.setTitle("Обрезать аудио");
        b.setView(root);
        b.setPositiveButton("Обрезать и отправить", (d, w) -> {
            Long fMs = parseMmSs(from.getText().toString());
            Long tMs = parseMmSs(to.getText().toString());
            if (fMs == null || tMs == null || tMs <= fMs) {
                toast("Не получилось разобрать время. Пример: 0:05");
                return;
            }
            new Thread(() -> {
                File res = trimAudio(srcPath, fMs, tMs);
                AndroidUtilities.runOnUIThread(() -> {
                    if (res == null) {
                        toast("Не получилось обрезать этот файл");
                    } else if (onDone != null) {
                        onDone.accept(res);
                    }
                });
            }).start();
        });
        b.setNegativeButton("Отмена", null);
        org.telegram.ui.ActionBar.AlertDialog dlg = b.create();
        dlg.show();
    }

    private static Long parseMmSs(String s) {
        if (s == null) return null;
        s = s.trim();
        try {
            if (s.contains(":")) {
                String[] p = s.split(":");
                long min = Long.parseLong(p[0].trim());
                long sec = Long.parseLong(p[1].trim());
                return (min * 60 + sec) * 1000L;
            }
            return (long) (Double.parseDouble(s) * 1000L);
        } catch (Throwable t) {
            return null;
        }
    }

    // ============================================================ история изменений

    /** Хранить историю изменений сообщений (своих и чужих) и показывать стрелочку. */
    public static boolean editHistory = true;

    private static final String EPREFS = "honeymod_edits";
    private static Set<String> edited;
    private static final Paint arrowBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Paint arrowLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static boolean arrowDown;

    static {
        arrowLine.setStyle(Paint.Style.STROKE);
        arrowLine.setStrokeCap(Paint.Cap.ROUND);
        arrowLine.setStrokeJoin(Paint.Join.ROUND);
    }

    private static SharedPreferences eprefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences(EPREFS, Context.MODE_PRIVATE);
    }

    private static synchronized void loadEdited() {
        if (edited != null) return;
        edited = new HashSet<>(eprefs().getStringSet("keys", new HashSet<String>()));
    }

    public static boolean hasHistory(MessageObject m) {
        ensureLoaded();
        if (!editHistory || m == null) return false;
        synchronized (HoneyMod.class) {
            loadEdited();
            return edited.contains(key(m));
        }
    }

    private static synchronized JSONArray loadHistory(String k) {
        try {
            return new JSONArray(eprefs().getString("h:" + k, "[]"));
        } catch (Throwable t) {
            return new JSONArray();
        }
    }

    private static synchronized void clearHistory(String k) {
        loadEdited();
        edited.remove(k);
        eprefs().edit().remove("h:" + k).putStringSet("keys", new HashSet<>(edited)).apply();
    }

    private static synchronized void appendEdit(String k, JSONObject e) {
        loadEdited();
        JSONArray arr = loadHistory(k);
        // защита от дубля: тот же апдейт мог прийти дважды (update + getDifference)
        JSONObject last = arr.length() > 0 ? arr.optJSONObject(arr.length() - 1) : null;
        if (last != null && last.optString("b").equals(e.optString("b")) && last.optString("a").equals(e.optString("a"))
                && last.optString("mb").equals(e.optString("mb")) && last.optString("ma").equals(e.optString("ma"))
                && last.optBoolean("f") == e.optBoolean("f")) {
            return;
        }
        arr.put(e);
        // не больше 50 записей на сообщение
        if (arr.length() > 50) {
            JSONArray cut = new JSONArray();
            for (int i = arr.length() - 50; i < arr.length(); i++) cut.put(arr.opt(i));
            arr = cut;
        }
        edited.add(k);
        eprefs().edit().putString("h:" + k, arr.toString()).putStringSet("keys", new HashSet<>(edited)).apply();
    }

    private static String clip(String s) {
        if (s == null) return "";
        return s.length() > 4000 ? s.substring(0, 4000) : s;
    }

    /** "Фото", "Видео", "Файл: имя" и т.д. Вебпревью не считаем вложением. */
    private static String mediaLabel(TLRPC.Message m) {
        TLRPC.MessageMedia md = m == null ? null : m.media;
        if (md == null) return "";
        String cn = md.getClass().getSimpleName();
        if (cn.contains("Empty") || cn.contains("WebPage") || cn.contains("Unsupported")) return "";
        if (cn.contains("Photo")) return "Фото";
        if (cn.contains("Document")) {
            TLRPC.Document d = md.document;
            if (d == null) return "Файл";
            String name = "";
            boolean video = false, voice = false, audio = false, sticker = false, anim = false;
            if (d.attributes != null) {
                for (int i = 0; i < d.attributes.size(); i++) {
                    TLRPC.DocumentAttribute a = d.attributes.get(i);
                    if (a instanceof TLRPC.TL_documentAttributeFilename) {
                        name = ((TLRPC.TL_documentAttributeFilename) a).file_name;
                    } else if (a instanceof TLRPC.TL_documentAttributeVideo) {
                        video = true;
                    } else if (a instanceof TLRPC.TL_documentAttributeAudio) {
                        if (((TLRPC.TL_documentAttributeAudio) a).voice) voice = true; else audio = true;
                    } else if (a instanceof TLRPC.TL_documentAttributeSticker) {
                        sticker = true;
                    } else if (a instanceof TLRPC.TL_documentAttributeAnimated) {
                        anim = true;
                    }
                }
            }
            if (sticker) return "Стикер";
            if (anim) return "GIF";
            if (voice) return "Голосовое";
            if (video) return "Видео";
            if (audio) return "Музыка" + (name == null || name.isEmpty() ? "" : ": " + name);
            return "Файл" + (name == null || name.isEmpty() ? "" : ": " + name);
        }
        if (cn.contains("Geo") || cn.contains("Venue")) return "Геопозиция";
        if (cn.contains("Contact")) return "Контакт";
        if (cn.contains("Poll")) return "Опрос";
        return "Медиа";
    }

    /** Подпись вложения для сравнения: тип + id файла (чтобы поймать замену фото на другое фото). */
    private static String mediaSig(TLRPC.Message m) {
        String l = mediaLabel(m);
        if (l.isEmpty()) return "";
        try {
            if (m.media.photo != null) return l + "#" + m.media.photo.id;
            if (m.media.document != null) return l + "#" + m.media.document.id;
        } catch (Throwable ignore) {
        }
        return l;
    }

    private static String entitySig(TLRPC.Message m) {
        if (m == null || m.entities == null || m.entities.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < m.entities.size(); i++) {
            TLRPC.MessageEntity en = m.entities.get(i);
            sb.append(en.getClass().getSimpleName()).append(':').append(en.offset).append(':').append(en.length).append(';');
        }
        return sb.toString();
    }

    /**
     * Вызывается из начала MessagesController.processUpdateArray (до того, как новое
     * сообщение записано в базу). Ищет правки сообщений, достаёт старую версию из базы
     * Telegram и сохраняет пару «было / стало». Работает и для чужих, и для своих правок.
     */
    public static void onUpdatesBatch(int account, ArrayList<TLRPC.Update> updates) {
        try {
            ensureLoaded();
            if (!editHistory || updates == null) return;
            for (int i = 0; i < updates.size(); i++) {
                TLRPC.Update u = updates.get(i);
                TLRPC.Message nm = null;
                if (u instanceof TLRPC.TL_updateEditMessage) {
                    nm = ((TLRPC.TL_updateEditMessage) u).message;
                } else if (u instanceof TLRPC.TL_updateEditChannelMessage) {
                    nm = ((TLRPC.TL_updateEditChannelMessage) u).message;
                }
                if (nm != null) onEditedMessage(account, nm);
            }
        } catch (Throwable ignore) {
            // мод не должен ломать обработку обновлений Telegram
        }
    }

    private static void onEditedMessage(final int account, final TLRPC.Message nm) {
        final long did = MessageObject.getDialogId(nm);
        final int mid = nm.id;
        final String newText = clip(nm.message);
        final String newMedia = mediaSig(nm);
        final String newEnt = entitySig(nm);
        final long when = nm.edit_date > 0 ? nm.edit_date * 1000L : System.currentTimeMillis();
        final MessagesStorage st = MessagesStorage.getInstance(account);
        // очередь базы выполняется по порядку, поэтому мы прочитаем старую версию раньше, чем её перезапишут
        st.getStorageQueue().postRunnable(() -> {
            SQLiteCursor c = null;
            try {
                c = st.getDatabase().queryFinalized("SELECT data FROM messages_v2 WHERE mid = ? AND uid = ?", mid, did);
                if (!c.next()) return;
                NativeByteBuffer data = c.byteBufferValue(0);
                if (data == null) return;
                TLRPC.Message old = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                data.reuse();
                if (old == null) return;
                String oldText = clip(old.message);
                String oldMedia = mediaSig(old);
                boolean textChanged = !oldText.equals(newText);
                boolean mediaChanged = !oldMedia.equals(newMedia);
                boolean fmtChanged = !entitySig(old).equals(newEnt);
                if (!textChanged && !mediaChanged && !fmtChanged) return;
                JSONObject e = new JSONObject();
                e.put("t", when);
                e.put("a", oldText);
                e.put("b", newText);
                e.put("ma", oldMedia.contains("#") ? oldMedia.substring(0, oldMedia.indexOf('#')) : oldMedia);
                e.put("mb", newMedia.contains("#") ? newMedia.substring(0, newMedia.indexOf('#')) : newMedia);
                e.put("f", fmtChanged && !textChanged);
                // вложение сменилось на другое того же типа: тоже показываем строку «Вложение»
                if (mediaChanged && e.optString("ma").equals(e.optString("mb"))) {
                    e.put("ma", e.optString("ma") + " (старое)");
                    e.put("mb", e.optString("mb") + " (новое)");
                }
                appendEdit(did + "_" + mid, e);
                AndroidUtilities.runOnUIThread(HoneyMod::refreshChatViews, 400);
            } catch (Throwable ignore) {
            } finally {
                if (c != null) c.dispose();
            }
        });
    }

    /** Перерисовать видимые сообщения, чтобы сразу появилась стрелочка. */
    private static void refreshChatViews() {
        try {
            BaseFragment f = LaunchActivity.getLastFragment();
            if (f instanceof ChatActivity) {
                invalidateChildren(((ChatActivity) f).getChatListView());
            }
        } catch (Throwable ignore) {
        }
    }

    private static void invalidateChildren(ViewGroup list) {
        if (list == null) return;
        for (int i = 0; i < list.getChildCount(); i++) list.getChildAt(i).invalidate();
    }

    // ---- стрелочка у сообщения

    private static boolean arrowCenter(MessageObject m, int bl, int bt, int br, int bb, int cellWidth, float[] out) {
        if (br <= bl || bb <= bt) return false;
        float r = dp(12);
        float cx, cy = bb - dp(18);
        // снаружи пузыря: у своих слева, у чужих справа
        cx = m.isOutOwner() ? bl - dp(16) : br + dp(16);
        if (cx - r < 0 || cx + r > cellWidth) {
            // нет места снаружи: рисуем в углу пузыря
            cx = m.isOutOwner() ? bl + dp(14) : br - dp(14);
            cy = bt + dp(14);
        }
        out[0] = cx;
        out[1] = cy;
        return true;
    }

    /** Вызывается из ChatMessageCell.draw. */
    public static void drawEditArrow(Canvas c, MessageObject m, int bl, int bt, int br, int bb, int cellWidth) {
        if (m == null || !hasHistory(m)) return;
        float[] p = new float[2];
        if (!arrowCenter(m, bl, bt, br, bb, cellWidth, p)) return;
        float r = dp(11);
        arrowBg.setColor(Theme.getColor(Theme.key_chat_serviceBackground));
        c.drawCircle(p[0], p[1], r, arrowBg);
        arrowLine.setColor(Theme.getColor(Theme.key_chat_serviceText));
        arrowLine.setStrokeWidth(dp(1.8f));
        // шеврон вниз
        float w = dp(4.5f), h = dp(2.5f);
        path.reset();
        path.moveTo(p[0] - w, p[1] - h);
        path.lineTo(p[0], p[1] + h);
        path.lineTo(p[0] + w, p[1] - h);
        c.drawPath(path, arrowLine);
    }

    /** Вызывается из начала ChatMessageCell.onTouchEvent. true - касание наше. */
    public static boolean onArrowTouch(MotionEvent e, MessageObject m, int bl, int bt, int br, int bb, int cellWidth) {
        if (m == null) return false;
        int a = e.getActionMasked();
        if (a == MotionEvent.ACTION_DOWN) {
            arrowDown = false;
            if (!hasHistory(m)) return false;
            float[] p = new float[2];
            if (!arrowCenter(m, bl, bt, br, bb, cellWidth, p)) return false;
            float r = dp(20);
            if (Math.abs(e.getX() - p[0]) <= r && Math.abs(e.getY() - p[1]) <= r) {
                arrowDown = true;
                return true;
            }
            return false;
        }
        if (!arrowDown) return false;
        if (a == MotionEvent.ACTION_UP) {
            arrowDown = false;
            float[] p = new float[2];
            if (arrowCenter(m, bl, bt, br, bb, cellWidth, p)
                    && Math.abs(e.getX() - p[0]) <= dp(20) && Math.abs(e.getY() - p[1]) <= dp(20)) {
                showHistory(m);
            }
        } else if (a == MotionEvent.ACTION_CANCEL) {
            arrowDown = false;
        }
        return true;
    }

    // ---- окно с историей

    private static TextView text(Context ctx, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(ctx);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(AndroidUtilities.bold());
        return t;
    }

    private static LinearLayout.LayoutParams lp(int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = top;
        return p;
    }

    private static TextView box(Context ctx, String s, int fill) {
        boolean empty = s == null || s.isEmpty();
        TextView t = text(ctx, empty ? "(пусто)" : s, 15, Theme.getColor(Theme.key_dialogTextBlack), false);
        if (empty) t.setAlpha(0.55f);
        t.setTextIsSelectable(true);
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(8));
        t.setBackground(g);
        int pd = dp(10);
        t.setPadding(pd, pd, pd, pd);
        return t;
    }

    public static void showHistory(final MessageObject m) {
        final BaseFragment f = LaunchActivity.getLastFragment();
        if (f == null || f.getParentActivity() == null || m == null) return;
        final Context ctx = f.getParentActivity();
        final String k = key(m);
        JSONArray arr = loadHistory(k);

        ScrollView sv = new ScrollView(ctx);
        LinearLayout ll = new LinearLayout(ctx);
        ll.setOrientation(LinearLayout.VERTICAL);
        ll.setPadding(dp(20), dp(4), dp(20), dp(8));
        sv.addView(ll, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        int gray = Theme.getColor(Theme.key_dialogTextGray2);
        SimpleDateFormat fmt = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
        int n = arr.length();
        if (n == 0) {
            ll.addView(text(ctx, "История пуста", 15, gray, false), lp(dp(8)));
        }
        for (int i = n - 1; i >= 0; i--) {
            JSONObject e = arr.optJSONObject(i);
            if (e == null) continue;
            String who = m.isOutOwner() ? "ваше изменение" : "изменение собеседника";
            ll.addView(text(ctx, "#" + (i + 1) + " · " + fmt.format(new Date(e.optLong("t"))) + " · " + who, 13, gray, true), lp(i == n - 1 ? dp(4) : dp(18)));
            String a = e.optString("a"), b = e.optString("b");
            boolean textChanged = !a.equals(b);
            if (textChanged) {
                ll.addView(text(ctx, "Было", 12, gray, false), lp(dp(8)));
                ll.addView(box(ctx, a, 0x33D9534F), lp(dp(3)));
                ll.addView(text(ctx, "Стало", 12, gray, false), lp(dp(8)));
                ll.addView(box(ctx, b, 0x335CB85C), lp(dp(3)));
            }
            String ma = e.optString("ma"), mb = e.optString("mb");
            if (!ma.equals(mb)) {
                ll.addView(text(ctx, "Вложение: " + (ma.isEmpty() ? "не было" : ma) + "  →  " + (mb.isEmpty() ? "убрано" : mb), 14,
                        Theme.getColor(Theme.key_dialogTextBlack), false), lp(dp(8)));
            }
            if (e.optBoolean("f")) {
                ll.addView(text(ctx, "Изменено форматирование текста (жирный, ссылки и т.п.)", 14,
                        Theme.getColor(Theme.key_dialogTextBlack), false), lp(dp(8)));
            }
        }

        AlertDialog.Builder b = new AlertDialog.Builder(ctx);
        b.setTitle("История изменений");
        b.setView(sv);
        b.setPositiveButton("Закрыть", null);
        if (n > 0) {
            b.setNegativeButton("Очистить", (d, w) -> {
                clearHistory(k);
                refreshChatViews();
            });
        }
        f.showDialog(b.create());
    }

    // ============================================================ цвета интерфейса

    /** Роли, которым можно задать свой цвет. Порядок совпадает во всех трёх массивах. */
    public static final String[] ROLE_IDS = {
            "headerBg", "headerText", "listBg", "pageBg", "text", "inBubble", "outBubble",
            "inText", "outText", "inputBg", "inputText", "chatName", "chatMsg"
    };
    public static final String[] ROLE_TITLES = {
            "Шапка (верхняя панель)", "Текст и значки шапки", "Фон списков и окон", "Фон разделов настроек", "Основной текст",
            "Входящие сообщения (пузырь)", "Исходящие сообщения (пузырь)", "Текст входящих", "Текст исходящих",
            "Панель ввода (фон)", "Панель ввода (текст)", "Имена в списке чатов", "Последнее сообщение в списке"
    };
    private static final int[][] ROLE_KEYS = {
            {Theme.key_actionBarDefault},
            {Theme.key_actionBarDefaultTitle, Theme.key_actionBarDefaultSubtitle, Theme.key_actionBarDefaultIcon},
            {Theme.key_windowBackgroundWhite},
            {Theme.key_windowBackgroundGray},
            {Theme.key_windowBackgroundWhiteBlackText},
            {Theme.key_chat_inBubble, Theme.key_chat_inBubbleSelected},
            {Theme.key_chat_outBubble, Theme.key_chat_outBubbleSelected},
            {Theme.key_chat_messageTextIn},
            {Theme.key_chat_messageTextOut},
            {Theme.key_chat_messagePanelBackground},
            {Theme.key_chat_messagePanelText},
            {Theme.key_chats_name},
            {Theme.key_chats_message}
    };
    private static final int[] roleColors = new int[ROLE_IDS.length];

    public static int getRoleColor(int idx) {
        ensureLoaded();
        return roleColors[idx];
    }

    public static void setRoleColor(int idx, int color) {
        ensureLoaded();
        roleColors[idx] = color == 0 ? 0 : (color | 0xFF000000);
        prefs().edit().putInt("role_" + ROLE_IDS[idx], roleColors[idx]).apply();
        rebuildAccent();
        Theme.refreshThemeColors();
    }

    public static void resetRoleColors() {
        ensureLoaded();
        SharedPreferences.Editor ed = prefs().edit();
        for (int i = 0; i < roleColors.length; i++) {
            roleColors[i] = 0;
            ed.remove("role_" + ROLE_IDS[i]);
        }
        ed.apply();
        rebuildAccent();
        Theme.refreshThemeColors();
    }

    private static void applyRoles(SparseIntArray m) {
        for (int i = 0; i < roleColors.length; i++) {
            int c = roleColors[i];
            if (c == 0) continue;
            int[] keys = ROLE_KEYS[i];
            for (int j = 0; j < keys.length; j++) {
                int v = c;
                // «выделенные» варианты пузырей чуть темнее основного цвета
                if (j == 1 && (i == 5 || i == 6)) v = blend(c, Color.BLACK, 0.1f);
                m.put(keys[j], v);
            }
        }
    }

    // ---------------------------------------------------------------- иконка приложения

    public static String iconTitle(org.telegram.ui.LauncherIconController.LauncherIcon icon) {
        return org.telegram.messenger.LocaleController.getString(icon.title);
    }
}
