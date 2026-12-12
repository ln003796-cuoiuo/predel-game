package com.predel.fnfinstaller;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.documentfile.provider.DocumentFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.io.File;
import java.io.FileOutputStream;

public class MainActivity extends Activity {
    private static final int PICK_ZIP = 10, PICK_FOLDER = 11;
    private Uri zipUri, folderUri;
    private TextView status;
    private Button installButton;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 36, 28, 28);
        root.setBackgroundColor(0xFFF4F5FA);

        TextView title = new TextView(this);
        title.setText("FNF MOD INSTALLER");
        title.setTextSize(25); title.setTextColor(0xFF171923);
        title.setGravity(Gravity.CENTER); title.setPadding(0, 8, 0, 24);
        root.addView(title);

        TextView desc = new TextView(this);
        desc.setText("Установка ZIP-модов для Friday Night Funkin’\n\n• Проверка _polymod_meta.json\n• api_version автоматически меняется на 0.8.8\n• Убирается лишняя папка-обёртка\n• ZIP безопасно распаковывается без выхода за пределы папки");
        desc.setTextSize(16); desc.setTextColor(0xFF333746);
        root.addView(desc);

        Button zipButton = makeButton("1. Выбрать ZIP-мод");
        zipButton.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/zip");
            startActivityForResult(i, PICK_ZIP);
        });
        root.addView(zipButton);

        Button folderButton = makeButton("2. Выбрать папку mods (или files, если mods нет)");
        folderButton.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(i, PICK_FOLDER);
        });
        root.addView(folderButton);

        installButton = makeButton("УСТАНОВИТЬ МОД");
        installButton.setEnabled(false);
        installButton.setOnClickListener(v -> install());
        root.addView(installButton);

        Button cacheButton = makeButton("Мод не загрузился?");
        cacheButton.setOnClickListener(v -> status.setText("Попробуй очистить только кеш Friday Night Funkin’:\n1. Открой настройки телефона.\n2. Приложения → Friday Night Funkin’.\n3. Память → Очистить кеш.\n\nНе нажимай «Очистить данные» — это может удалить настройки и сохранения."));
        root.addView(cacheButton);

        status = new TextView(this);
        status.setText("Сначала выбери ZIP-архив и папку mods.");
        status.setTextSize(15); status.setTextColor(0xFF414657);
        status.setPadding(0, 24, 0, 0);
        root.addView(status);

        TextView note = new TextView(this);
        note.setText("\nВажно для Android 11–14: система обычно запрещает выбирать Android/data через стандартный проводник. Если папка игры недоступна, это ограничение Android, а не ошибка архива. Приложение не обходит защиту и не требует root.");
        note.setTextSize(13); note.setTextColor(0xFF8A4B18);
        root.addView(note);

        ScrollView scroll = new ScrollView(this); scroll.addView(root); setContentView(scroll);
    }

    private Button makeButton(String text) {
        Button b = new Button(this); b.setText(text); b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, 18, 0, 0); b.setLayoutParams(lp); return b;
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode == PICK_ZIP) {
            zipUri = data.getData();
            status.setText("ZIP выбран: " + displayName(zipUri));
        } else if (requestCode == PICK_FOLDER) {
            folderUri = data.getData();
            int flags = data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            try { getContentResolver().takePersistableUriPermission(folderUri, flags); } catch (Exception ignored) {}
            DocumentFile dir = DocumentFile.fromTreeUri(this, folderUri);
            if (dir == null || !dir.isDirectory() || !dir.canWrite()) {
                folderUri = null;
                status.setText("Нет доступа на запись в эту папку. На Android 11+ папка Android/data часто заблокирована системой.");
            } else status.setText("Папка выбрана: " + dir.getName());
        }
        installButton.setEnabled(zipUri != null && folderUri != null);
    }

    private String displayName(Uri uri) {
        try (android.database.Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int n = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (n >= 0) return c.getString(n);
            }
        } catch (Exception ignored) {}
        return uri.getLastPathSegment();
    }

    private void install() {
        installButton.setEnabled(false);
        status.setText("Распаковка и проверка архива…");
        new Thread(() -> {
            try {
                File temp = new File(getCacheDir(), "fnf_mod_" + System.currentTimeMillis());
                if (!temp.mkdirs()) throw new Exception("Не удалось создать временную папку.");
                unzip(zipUri, temp);
                File meta = findMeta(temp);
                if (meta == null) throw new Exception("В ZIP не найден _polymod_meta.json.");
                String json = readText(meta);
                Pattern p = Pattern.compile("(\\\"api_version\\\"\\s*:\\s*)\\\"[^\\\"]*\\\"");
                Matcher m = p.matcher(json);
                if (!m.find()) throw new Exception("В _polymod_meta.json нет поля api_version.");
                json = m.replaceFirst(Matcher.quoteReplacement(m.group(1) + "\"0.8.8\""));
                writeText(meta, json);

                File modRoot = temp;
                File[] topLevel = temp.listFiles();
                File metaParent = meta.getParentFile();
                int metaDepth = 0;
                File cursor = metaParent;
                while (cursor != null && !cursor.equals(temp)) { metaDepth++; cursor = cursor.getParentFile(); }
                if (topLevel != null && topLevel.length == 1 && topLevel[0].isDirectory() && metaDepth >= 2) {
                    modRoot = topLevel[0]; // Strip only the redundant outer wrapper; keep the mod's own folder.
                }
                if (modRoot == null) throw new Exception("Неверная структура архива.");
                String modName = safeName(stripZip(displayName(zipUri)));
                DocumentFile selectedFolder = DocumentFile.fromTreeUri(this, folderUri);
                DocumentFile target = selectedFolder;
                if (selectedFolder != null && "files".equalsIgnoreCase(selectedFolder.getName())) {
                    target = selectedFolder.findFile("mods");
                    if (target == null) target = selectedFolder.createDirectory("mods");
                }
                if (target == null || !target.isDirectory() || !target.canWrite()) throw new Exception("Не удалось открыть или создать папку mods.");
                DocumentFile existing = target.findFile(modName);
                if (existing != null) existing.delete();
                DocumentFile modDir = target.createDirectory(modName);
                if (modDir == null) throw new Exception("Не удалось создать папку мода. Проверь доступ к mods.");
                copyTree(modRoot, modDir);
                deleteTree(temp);
                runOnUiThread(() -> status.setText("Готово! Мод установлен в папку " + modName + ".\napi_version установлен: 0.8.8"));
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                runOnUiThread(() -> status.setText("Не удалось установить мод:\n" + msg + "\n\nЕсли мод уже установлен, но не загрузился в игре, попробуй очистить кеш Friday Night Funkin’ (не очищай данные приложения)."));
            } finally {
                runOnUiThread(() -> installButton.setEnabled(zipUri != null && folderUri != null));
            }
        }).start();
    }

    private void unzip(Uri uri, File dest) throws Exception {
        InputStream raw = getContentResolver().openInputStream(uri);
        if (raw == null) throw new Exception("Не удалось открыть ZIP.");
        try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(raw))) {
            ZipEntry entry;
            byte[] buf = new byte[8192];
            while ((entry = in.getNextEntry()) != null) {
                File out = new File(dest, entry.getName());
                String base = dest.getCanonicalPath() + File.separator;
                if (!out.getCanonicalPath().startsWith(base)) throw new Exception("В архиве обнаружен небезопасный путь.");
                if (entry.isDirectory()) out.mkdirs();
                else {
                    File parent = out.getParentFile(); if (parent != null) parent.mkdirs();
                    try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out))) {
                        int n; while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    }
                }
                in.closeEntry();
            }
        }
    }

    private String readText(File file) throws Exception {
        try (InputStream in = new java.io.FileInputStream(file); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[4096]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }
    private void writeText(File file, String text) throws Exception {
        try (OutputStream out = new FileOutputStream(file)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
    }

    private File findMeta(File dir) {
        File[] files = dir.listFiles(); if (files == null) return null;
        for (File f : files) {
            if (f.isFile() && f.getName().equals("_polymod_meta.json")) return f;
        }
        for (File f : files) if (f.isDirectory()) { File found = findMeta(f); if (found != null) return found; }
        return null;
    }

    private void copyTree(File source, DocumentFile target) throws Exception {
        File[] files = source.listFiles(); if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                DocumentFile d = target.createDirectory(f.getName());
                if (d == null) throw new Exception("Не удалось создать " + f.getName());
                copyTree(f, d);
            } else {
                DocumentFile d = target.createFile("application/octet-stream", f.getName());
                if (d == null) throw new Exception("Не удалось создать файл " + f.getName());
                try (InputStream in = new java.io.FileInputStream(f);
                     OutputStream out = getContentResolver().openOutputStream(d.getUri(), "w")) {
                    if (out == null) throw new Exception("Нет доступа для записи файла.");
                    byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n);
                }
            }
        }
    }

    private String stripZip(String name) { return name != null && name.toLowerCase().endsWith(".zip") ? name.substring(0, name.length()-4) : name; }
    private String safeName(String name) { return name == null || name.trim().isEmpty() ? "FNF-Mod" : name.replaceAll("[/\\\\:*?\\\"<>|]", "_"); }
    private void deleteTree(File f) { File[] c=f.listFiles(); if(c!=null) for(File x:c) deleteTree(x); f.delete(); }
}
