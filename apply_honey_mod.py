#!/usr/bin/env python3
"""Вставляет мод «Мёд» в исходники Telegram-FOSS (проверено на 10.14.3).

Использование:
    python3 apply_honey_mod.py /путь/к/Telegram-FOSS
Скрипт копирует HoneyMod.java, HoneyModSettingsActivity.java, ресурсы иконок и правит исходники. Каждая правка ищет точное
место в коде; если место не найдено (другая версия), скрипт остановится и
скажет, какая правка не прошла. Повторный запуск безопасен.
"""
import os
import re
import shutil
import sys

root = sys.argv[1] if len(sys.argv) > 1 else "."
base = os.path.join(root, "TMessagesProj", "src", "main", "java", "org", "telegram")
here = os.path.dirname(os.path.abspath(__file__))


def edit(rel, old, new, tag):
    path = os.path.join(base, rel)
    with open(path, encoding="utf-8") as f:
        s = f.read()
    if "HONEY:" + tag in s or new in s:
        print("уже применено:", tag)
        return
    n = s.count(old)
    if n != 1:
        sys.exit("ОШИБКА: правка '%s' не прошла: нашлось мест: %d (нужно 1) в %s" % (tag, n, rel))
    s = s.replace(old, new)
    with open(path, "w", encoding="utf-8") as f:
        f.write(s)
    print("применено:", tag)


def edit_after_regex(rel, pattern, make_text, tag):
    """Вставляет текст сразу после единственного совпадения регулярного выражения."""
    path = os.path.join(base, rel)
    with open(path, encoding="utf-8") as f:
        s = f.read()
    if "HONEY:" + tag in s:
        print("уже применено:", tag)
        return
    found = list(re.finditer(pattern, s))
    if len(found) != 1:
        sys.exit("ОШИБКА: правка '%s' не прошла: нашлось мест: %d (нужно 1) в %s" % (tag, len(found), rel))
    m = found[0]
    s = s[:m.end()] + make_text(m) + s[m.end():]
    with open(path, "w", encoding="utf-8") as f:
        f.write(s)
    print("применено:", tag)


shutil.copy(os.path.join(here, "HoneyMod.java"), os.path.join(base, "messenger", "HoneyMod.java"))
shutil.copy(os.path.join(here, "HoneyModSettingsActivity.java"), os.path.join(base, "ui", "HoneyModSettingsActivity.java"))
# Ресурсы (иконки) лежат в репозитории плоско, без подпапок (GitHub-загрузка файлов
# не умеет папки через веб-интерфейс), имя файла кодирует путь: res_<папка>_<имя>.xml
res_dst = os.path.join(root, "TMessagesProj", "src", "main", "res")
for fn in os.listdir(here):
    if fn.startswith("res_") and fn.endswith(".xml"):
        rest = fn[len("res_"):-len(".xml")]
        folder, name = rest.split("_", 1)
        dst_dir = os.path.join(res_dst, folder)
        os.makedirs(dst_dir, exist_ok=True)
        shutil.copy(os.path.join(here, fn), os.path.join(dst_dir, name + ".xml"))
print("скопированы HoneyMod.java, HoneyModSettingsActivity.java, ресурсы иконок")

# 1. Удалённые собеседником сообщения не удаляются, а помечаются.
edit(
    "messenger/MessagesController.java",
    "        LongSparseArray<ArrayList<Integer>> deletedMessagesFinal = deletedMessages;\n",
    "        // HONEY:keepdeleted\n"
    "        if (HoneyMod.keepDeleted && deletedMessages != null) {\n"
    "            for (int hk = 0; hk < deletedMessages.size(); hk++) {\n"
    "                HoneyMod.markDeleted(deletedMessages.keyAt(hk), deletedMessages.valueAt(hk));\n"
    "            }\n"
    "            deletedMessages = null;\n"
    "        }\n"
    "        LongSparseArray<ArrayList<Integer>> deletedMessagesFinal = deletedMessages;\n",
    "keepdeleted",
)

# 2. Смешной текст вместо «печатает…» в личных чатах.
edit(
    "messenger/MessagesController.java",
    '                            text = LocaleController.getString("Typing", R.string.Typing);\n'
    "                        }\n"
    "                        type = 0;\n",
    '                            text = HoneyMod.typingText(LocaleController.getString("Typing", R.string.Typing)); // HONEY:typing\n'
    "                        }\n"
    "                        type = 0;\n",
    "typing",
)

# 3. Меню скрепки: кнопки «Мёд» и «Скотч».
f = "ui/Components/ChatAttachAlert.java"
edit(f, "        private int locationButton;\n        private int buttonsCount;\n",
     "        private int locationButton;\n        private int honeyButton; // HONEY:fields\n        private int tapeButton;\n        private int buttonsCount;\n",
     "attach-fields")
edit(f, "            locationButton = -1;\n            attachBotsStartRow = -1;\n",
     "            locationButton = -1;\n            honeyButton = -1; // HONEY:reset\n            tapeButton = -1;\n            attachBotsStartRow = -1;\n",
     "attach-reset")
edit(f, "                musicButton = buttonsCount++;\n            }\n            super.notifyDataSetChanged();\n",
     "                musicButton = buttonsCount++;\n"
     "                honeyButton = buttonsCount++; // HONEY:buttons\n"
     "                tapeButton = buttonsCount++;\n"
     "            }\n            super.notifyDataSetChanged();\n",
     "attach-buttons")
edit(f, "                    } else if (position == quickRepliesButton) {\n",
     "                    } else if (position == honeyButton) { // HONEY:bind\n"
     "                        attachButton.setTextAndIcon(org.telegram.messenger.HoneyMod.BUTTON_HONEY, \"Мёд\", Theme.chat_attachButtonDrawables[5], Theme.key_chat_attachPollBackground, Theme.key_chat_attachPollText);\n"
     "                        attachButton.setTag(org.telegram.messenger.HoneyMod.BUTTON_HONEY);\n"
     "                    } else if (position == tapeButton) {\n"
     "                        attachButton.setTextAndIcon(org.telegram.messenger.HoneyMod.BUTTON_TAPE, \"Скотч\", Theme.chat_attachButtonDrawables[2], Theme.key_chat_attachFileBackground, Theme.key_chat_attachFileText);\n"
     "                        attachButton.setTag(org.telegram.messenger.HoneyMod.BUTTON_TAPE);\n"
     "                    } else if (position == quickRepliesButton) {\n",
     "attach-bind")
edit(f, "                int num = view.getTag() instanceof Integer ? (Integer) view.getTag() : -1;\n                if (num == 1) {\n",
     "                int num = view.getTag() instanceof Integer ? (Integer) view.getTag() : -1;\n"
     "                if (num == org.telegram.messenger.HoneyMod.BUTTON_HONEY || num == org.telegram.messenger.HoneyMod.BUTTON_TAPE) { // HONEY:click\n"
     "                    org.telegram.messenger.HoneyMod.selectTool(num);\n"
     "                    dismiss();\n"
     "                    return;\n"
     "                }\n"
     "                if (num == 1) {\n",
     "attach-click")

# 4. Рисование мёда, скотча, огонька, метки «удалено» и обработка касаний в ячейке сообщения.
f = "ui/Cells/ChatMessageCell.java"
edit(f, "import org.telegram.messenger.FileLoader;\n",
     "import org.telegram.messenger.FileLoader;\nimport org.telegram.messenger.HoneyMod; // HONEY:import\n",
     "cell-import")
edit(f, "    @Override\n    protected void onDraw(Canvas canvas) {\n        if (currentMessageObject == null || doNotDraw) {\n",
     "    @Override // HONEY:draw\n"
     "    public void draw(Canvas canvas) {\n"
     "        super.draw(canvas);\n"
     "        if (currentMessageObject != null && !doNotDraw) {\n"
     "            HoneyMod.drawOverlays(canvas, currentMessageObject,\n"
     "                    getBackgroundDrawableLeft(), getBackgroundDrawableTop(), getBackgroundDrawableRight(), getBackgroundDrawableBottom(),\n"
     "                    photoImage.getImageX(), photoImage.getImageY(), photoImage.getImageWidth(), photoImage.getImageHeight());\n"
     "        }\n"
     "    }\n\n"
     "    @Override\n    protected void onDraw(Canvas canvas) {\n        if (currentMessageObject == null || doNotDraw) {\n",
     "cell-draw")
edit(f, "    public boolean onTouchEvent(MotionEvent event) {\n        if (currentMessageObject == null || delegate != null && !delegate.canPerformActions() || animationRunning) {\n",
     "    public boolean onTouchEvent(MotionEvent event) {\n"
     "        if (currentMessageObject != null && HoneyMod.onCellTouch(event, currentMessageObject, photoImage.getImageX(), photoImage.getImageY(), photoImage.getImageWidth(), photoImage.getImageHeight())) { // HONEY:touch\n"
     "            invalidate();\n"
     "            return true;\n"
     "        }\n"
     "        if (currentMessageObject == null || delegate != null && !delegate.canPerformActions() || animationRunning) {\n",
     "cell-touch")

# 5. «Сохранить в Избранное» для любого сообщения.
f = "ui/ChatActivity.java"
edit(f, "    private final static int OPTION_EDIT_PRICE = 107;\n",
     "    private final static int OPTION_EDIT_PRICE = 107;\n    private final static int OPTION_HONEY_SAVE = 9001; // HONEY:option\n",
     "chat-option-const")
edit(f, "            if (options.isEmpty() && optionsView == null) {\n                return false;\n            }\n",
     "            if (selectedObject != null && chatMode == 0 && !selectedObject.isSponsored()) { // HONEY:menu\n"
     "                items.add(\"Сохранить в Избранное\");\n"
     "                options.add(OPTION_HONEY_SAVE);\n"
     "                icons.add(R.drawable.msg_saved);\n"
     "            }\n\n"
     "            if (options.isEmpty() && optionsView == null) {\n                return false;\n            }\n",
     "chat-menu")
edit(f, "        switch (option) {\n            case OPTION_RETRY: {\n",
     "        switch (option) {\n"
     "            case OPTION_HONEY_SAVE: { // HONEY:save\n"
     "                ArrayList<MessageObject> toSave = new ArrayList<>();\n"
     "                if (selectedObjectGroup != null) {\n"
     "                    toSave.addAll(selectedObjectGroup.messages);\n"
     "                } else {\n"
     "                    toSave.add(selectedObject);\n"
     "                }\n"
     "                getSendMessagesHelper().sendMessage(toSave, getUserConfig().getClientUserId(), false, false, true, 0);\n"
     "                android.widget.Toast.makeText(getParentActivity(), \"Сохранено в Избранное\", android.widget.Toast.LENGTH_SHORT).show();\n"
     "                break;\n"
     "            }\n"
     "            case OPTION_RETRY: {\n",
     "chat-save")

# ---------------------------------------------------------------------------
# 6. Вкладка «Настройки мода»: режим призрака, шрифт, цвет, иконки
# ---------------------------------------------------------------------------

# 6.1 Режим призрака: один перехватчик всех запросов к серверу.
edit(
    "tgnet/ConnectionsManager.java",
    "    private void sendRequestInternal(TLObject object, RequestDelegate onComplete, RequestDelegateTimestamp onCompleteTimestamp, QuickAckDelegate onQuickAck, WriteToSocketDelegate onWriteToSocket, int flags, int datacenterId, int connectionType, boolean immediate, int requestToken) {\n",
    "    private void sendRequestInternal(TLObject object, RequestDelegate onComplete, RequestDelegateTimestamp onCompleteTimestamp, QuickAckDelegate onQuickAck, WriteToSocketDelegate onWriteToSocket, int flags, int datacenterId, int connectionType, boolean immediate, int requestToken) {\n"
    "        if (org.telegram.messenger.HoneyMod.ghostBlocks(object)) { // HONEY:ghost\n"
    "            TLObject fake = org.telegram.messenger.HoneyMod.ghostFakeResponse(currentAccount, object);\n"
    "            if (onComplete != null) {\n"
    "                onComplete.run(fake, null);\n"
    "            } else if (onCompleteTimestamp != null) {\n"
    "                onCompleteTimestamp.run(fake, null, 0);\n"
    "            }\n"
    "            return;\n"
    "        }\n",
    "ghost",
)

# 6.2 Шрифты.
f = "messenger/AndroidUtilities.java"
edit(f, "    public static Typeface bold() {\n",
     "    public static Typeface bold() {\n"
     "        Typeface honeyBold = HoneyMod.fontFor(TYPEFACE_ROBOTO_MEDIUM); // HONEY:font-bold\n"
     "        if (honeyBold != null) {\n"
     "            return honeyBold;\n"
     "        }\n",
     "font-bold")
edit(f, "    public static Typeface getTypeface(String assetPath) {\n        synchronized (typefaceCache) {\n",
     "    public static Typeface getTypeface(String assetPath) {\n"
     "        Typeface honeyFont = HoneyMod.fontFor(assetPath); // HONEY:typeface\n"
     "        if (honeyFont != null) {\n"
     "            return honeyFont;\n"
     "        }\n"
     "        synchronized (typefaceCache) {\n",
     "typeface")

# 6.3 Цвет акцента и шрифт текста сообщений.
f = "ui/ActionBar/Theme.java"
edit(f, "    public static int getColor(int key, boolean[] isDefault, boolean ignoreAnimation) {\n",
     "    public static int getColor(int key, boolean[] isDefault, boolean ignoreAnimation) {\n"
     "        int honeyColor = org.telegram.messenger.HoneyMod.colorOverride(key); // HONEY:color\n"
     "        if (honeyColor != 0) {\n"
     "            return honeyColor;\n"
     "        }\n",
     "color")
edit(f, "    public static void applyChatTheme(boolean fontsOnly, boolean bg) {\n        if (chat_msgTextPaint == null) {\n            return;\n        }\n",
     "    public static void applyChatTheme(boolean fontsOnly, boolean bg) {\n        if (chat_msgTextPaint == null) {\n            return;\n        }\n"
     "        org.telegram.messenger.HoneyMod.applyChatFont(chat_msgTextPaint); // HONEY:chatfont\n",
     "chatfont")

# 6.4 Иконки приложения: два новых значка (видны и в Оформлении, и в «Настройках мода»).
edit(
    "ui/LauncherIconController.java",
    "        NOX(\"NoxIcon\", R.mipmap.icon_2_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconNox, true);\n",
    "        NOX(\"NoxIcon\", R.mipmap.icon_2_background_sa, R.mipmap.icon_foreground_sa, R.string.AppIconNox, true),\n"
    "        HONEY(\"HoneyIcon\", R.drawable.honey_icon_bg_1, R.drawable.honey_icon_fg_1, R.string.AppIconHoney), // HONEY:icons\n"
    "        HIVE(\"HiveIcon\", R.drawable.honey_icon_bg_2, R.drawable.honey_icon_fg_2, R.string.AppIconHive);\n",
    "icons-enum",
)
edit(
    "../../../AndroidManifest.xml",
    "        <activity-alias\n            android:enabled=\"false\"\n            android:name=\"org.telegram.messenger.VintageIcon\"\n",
    "        <!-- HONEY:aliases -->\n"
    "        <activity-alias\n            android:enabled=\"false\"\n            android:name=\"org.telegram.messenger.HoneyIcon\"\n"
    "            android:targetActivity=\"org.telegram.ui.LaunchActivity\"\n"
    "            android:icon=\"@drawable/honey_icon_1\"\n            android:roundIcon=\"@drawable/honey_icon_1\"\n            android:exported=\"true\">\n"
    "            <intent-filter>\n                <action android:name=\"android.intent.action.MAIN\" />\n"
    "                <category android:name=\"android.intent.category.LAUNCHER\" />\n"
    "                <category android:name=\"android.intent.category.MULTIWINDOW_LAUNCHER\" />\n            </intent-filter>\n"
    "            <meta-data android:name=\"android.app.shortcuts\" android:resource=\"@xml/shortcuts\" />\n        </activity-alias>\n\n"
    "        <activity-alias\n            android:enabled=\"false\"\n            android:name=\"org.telegram.messenger.HiveIcon\"\n"
    "            android:targetActivity=\"org.telegram.ui.LaunchActivity\"\n"
    "            android:icon=\"@drawable/honey_icon_2\"\n            android:roundIcon=\"@drawable/honey_icon_2\"\n            android:exported=\"true\">\n"
    "            <intent-filter>\n                <action android:name=\"android.intent.action.MAIN\" />\n"
    "                <category android:name=\"android.intent.category.LAUNCHER\" />\n"
    "                <category android:name=\"android.intent.category.MULTIWINDOW_LAUNCHER\" />\n            </intent-filter>\n"
    "            <meta-data android:name=\"android.app.shortcuts\" android:resource=\"@xml/shortcuts\" />\n        </activity-alias>\n\n"
    "        <activity-alias\n            android:enabled=\"false\"\n            android:name=\"org.telegram.messenger.VintageIcon\"\n",
    "icons-manifest",
)

# 6.5 Пункт «Настройки мода» в настройках (ProfileActivity).
f = "ui/ProfileActivity.java"
edit(f, "    private int languageRow;\n", "    private int languageRow;\n    private int honeyRow; // HONEY:settings-field\n", "settings-field")
edit(f, "        languageRow = -1;\n", "        languageRow = -1;\n        honeyRow = -1; // HONEY:settings-reset\n", "settings-reset")
edit(f, "                languageRow = rowCount++;\n", "                languageRow = rowCount++;\n                honeyRow = rowCount++; // HONEY:settings-row\n", "settings-row")
edit(f, "            } else if (position == languageRow) {\n                presentFragment(new LanguageSelectActivity());\n",
     "            } else if (position == honeyRow) { // HONEY:settings-click\n                presentFragment(new HoneyModSettingsActivity());\n"
     "            } else if (position == languageRow) {\n                presentFragment(new LanguageSelectActivity());\n",
     "settings-click")
edit(f, "                    } else if (position == languageRow) {\n                        textCell.setTextAndValueAndIcon(LocaleController.getString(\"Language\"",
     "                    } else if (position == honeyRow) { // HONEY:settings-bind\n"
     "                        textCell.setTextAndIcon(\"Настройки мода\", R.drawable.msg2_help, true);\n"
     "                    } else if (position == languageRow) {\n                        textCell.setTextAndValueAndIcon(LocaleController.getString(\"Language\"",
     "settings-bind")
edit(f, "                return position == notificationRow || position == numberRow || position == privacyRow ||\n",
     "                return position == honeyRow || position == notificationRow || position == numberRow || position == privacyRow || // HONEY:settings-enabled\n",
     "settings-enabled")
edit(f, "                    position == languageRow || position == dataRow || position == chatRow ||\n",
     "                    position == honeyRow || position == languageRow || position == dataRow || position == chatRow || // HONEY:settings-type\n",
     "settings-type")

# ---------------------------------------------------------------------------
# 7. История изменений сообщений: стрелочка у сообщения -> «было / стало»
# ---------------------------------------------------------------------------

# 7.1 Ловим правки (чужие и свои) в начале обработки пачки обновлений, до записи в базу.
edit_after_regex(
    "messenger/MessagesController.java",
    r"public (?:void|boolean) processUpdateArray\(\s*ArrayList<TLRPC\.Update> (\w+),[^)]*\)\s*\{\n",
    lambda m: "        HoneyMod.onUpdatesBatch(currentAccount, %s); // HONEY:edits\n" % m.group(1),
    "edits",
)

# 7.2 Стрелочка рисуется рядом с пузырём, касание по ней открывает историю.
f = "ui/Cells/ChatMessageCell.java"
edit(f, "            HoneyMod.drawOverlays(canvas, currentMessageObject,\n",
     "            HoneyMod.drawEditArrow(canvas, currentMessageObject, getBackgroundDrawableLeft(), getBackgroundDrawableTop(), getBackgroundDrawableRight(), getBackgroundDrawableBottom(), getMeasuredWidth()); // HONEY:edit-draw\n"
     "            HoneyMod.drawOverlays(canvas, currentMessageObject,\n",
     "edit-draw")
edit(f, "        if (currentMessageObject != null && HoneyMod.onCellTouch(event,",
     "        if (currentMessageObject != null && HoneyMod.onArrowTouch(event, currentMessageObject, getBackgroundDrawableLeft(), getBackgroundDrawableTop(), getBackgroundDrawableRight(), getBackgroundDrawableBottom(), getMeasuredWidth())) { // HONEY:edit-touch\n"
     "            return true;\n"
     "        }\n"
     "        if (currentMessageObject != null && HoneyMod.onCellTouch(event,",
     "edit-touch")

# ---------------------------------------------------------------------------
# 8. Одноразовые сообщения (с огоньком): как обычные, не «сгорают», помечаются по выбору
# ---------------------------------------------------------------------------

# 8.1 Не отмечаем одноразовое сообщение прочитанным (именно это его сжигает).
edit_after_regex(
    "messenger/MessagesController.java",
    r"public void markMessageContentAsRead\(MessageObject (\w+)\)\s*\{\n",
    lambda m: "        if (HoneyMod.skipOnceRead(%s)) { // HONEY:once-read\n            return;\n        }\n" % m.group(1),
    "once-read",
)

# 8.2 MessageObject: проверки «секретное / одноразовое» говорят «нет» -> сообщение выглядит и открывается как обычное.
# Методы, которых нет в этой версии, пропускаются; isSecretMedia обязателен.
for name in ["isSecretMedia", "isSecretPhoto", "isRoundOnce", "isVoiceOnce", "isOnce", "needDrawBluredPreview"]:
    path = os.path.join(base, "messenger", "MessageObject.java")
    with open(path, encoding="utf-8") as fh:
        src = fh.read()
    pat = r"public boolean %s\(\)\s*\{\n" % name
    if not re.search(pat, src):
        if name == "isSecretMedia":
            sys.exit("ОШИБКА: в MessageObject.java не найден isSecretMedia(). Пришли мне файл или версию.")
        print("пропущено (нет в этой версии):", name)
        continue
    edit_after_regex(
        "messenger/MessageObject.java", pat,
        lambda m: "        if (HoneyMod.looksNormal(this)) return false; // HONEY:once-%s\n" % name,
        "once-" + name,
    )

print("Готово. Теперь собери проект в Android Studio.")
