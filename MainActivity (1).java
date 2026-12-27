package app.karugram;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;

public class MainActivity extends Activity {
    static final String URL_BASE = "https://vtnoeueeboyysjegmvsa.supabase.co";
    static final String KEY = "sb_publishable_Euzg4NtqHnT_AanInO-6mQ_wuULz6Fe";

    interface Job { String run() throws Exception; }
    interface Done { void ok(String result) throws Exception; }

    final ExecutorService net = Executors.newSingleThreadExecutor();
    final Handler ui = new Handler();
    SharedPreferences prefs;
    LinearLayout root;
    int screen = 0;
    boolean inChat = false;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("session", MODE_PRIVATE);
        if (prefs.contains("access")) showChats(); else showLogin();
    }

    // ---------- сеть ----------
    String http(String method, String path, String body, boolean auth) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(URL_BASE + path).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestMethod(method);
        c.setRequestProperty("apikey", KEY);
        if (auth) c.setRequestProperty("Authorization", "Bearer " + prefs.getString("access", ""));
        if (path.contains("on_conflict")) c.setRequestProperty("Prefer", "resolution=ignore-duplicates");
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.UTF_8)); }
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[4096];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            in.close();
        }
        String text = out.toString("UTF-8");
        if (code >= 400) throw new IOException(code + " " + text);
        return text;
    }

    // запрос от имени пользователя, при просроченном входе обновляет его
    String api(String method, String path, String body) throws Exception {
        try {
            return http(method, path, body, true);
        } catch (IOException e) {
            if (!String.valueOf(e.getMessage()).startsWith("401")) throw e;
            JSONObject req = new JSONObject().put("refresh_token", prefs.getString("refresh", ""));
            save(new JSONObject(http("POST", "/auth/v1/token?grant_type=refresh_token", req.toString(), false)));
            return http(method, path, body, true);
        }
    }

    void save(JSONObject s) throws JSONException {
        prefs.edit().putString("access", s.getString("access_token"))
            .putString("refresh", s.getString("refresh_token"))
            .putString("uid", s.getJSONObject("user").getString("id")).commit();
    }

    void run(Job job, Done done) {
        final int mine = screen;
        net.execute(() -> {
            try {
                String result = job.run();
                runOnUiThread(() -> {
                    if (mine != screen) return;
                    try { done.ok(result); } catch (Exception e) { toast(e.getMessage()); }
                });
            } catch (Exception e) {
                runOnUiThread(() -> { if (mine == screen) toast(e.getMessage()); });
            }
        });
    }

    // ---------- интерфейс ----------
    void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    void newScreen(String title) {
        screen++;
        inChat = false;
        ui.removeCallbacksAndMessages(null);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(24, 24, 24, 24);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(24);
        t.setPadding(8, 8, 8, 24);
        root.addView(t);
        setContentView(root);
    }

    EditText input(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        return e;
    }

    Button button(String text, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setOnClickListener(l);
        return b;
    }

    LinearLayout scrollList(ScrollView scroll) {
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return list;
    }

    // ---------- вход ----------
    static String phoneDigits(String raw) {
        String d = raw.replaceAll("[^0-9]", "");
        if (d.length() == 11 && d.startsWith("8")) d = "7" + d.substring(1);
        return d.matches("7[0-9]{10}") ? d : null;
    }

    static String show(String username) {
        return username.matches("u7[0-9]{10}") ? "+" + username.substring(1) : username;
    }

    void showLogin() {
        newScreen("KapyGram");
        EditText phone = input("Введите номер телефона (+7...)");
        phone.setInputType(InputType.TYPE_CLASS_PHONE);
        root.addView(phone);
        root.addView(button("Получить код", v -> {
            String d = phoneDigits(phone.getText().toString());
            if (d == null) { toast("Номер вида +7 9XX XXX-XX-XX"); return; }
            v.setEnabled(false);
            ui.postDelayed(() -> v.setEnabled(true), 5000);
            run(() -> http("POST", "/rest/v1/rpc/request_code",
                    new JSONObject().put("p_phone", "+" + d).toString(), false),
                r -> showCode(d));
        }));
    }

    void showCode(String d) {
        newScreen("Код из бота");
        EditText code = input("8 цифр");
        code.setInputType(InputType.TYPE_CLASS_NUMBER);
        root.addView(code);
        root.addView(button("Войти", v -> {
            String c = code.getText().toString().trim();
            if (c.length() != 8) { toast("Введите 8 цифр"); return; }
            run(() -> {
                String body = new JSONObject().put("email", "p" + d + "@kapygram.app").put("password", c).toString();
                save(new JSONObject(http("POST", "/auth/v1/token?grant_type=password", body, false)));
                JSONObject profile = new JSONObject().put("id", prefs.getString("uid", ""))
                    .put("username", "u" + d).put("name", "+" + d);
                api("POST", "/rest/v1/profiles?on_conflict=id", profile.toString());
                return "";
            }, r -> showChats());
        }));
        root.addView(button("Назад", v -> showLogin()));
    }

    // ---------- список чатов ----------
    void showChats() {
        newScreen("Чаты");
        EditText who = input("Номер собеседника (+7...)");
        root.addView(who);
        root.addView(button("Написать", v -> {
            String d = phoneDigits(who.getText().toString());
            if (d == null) { toast("Неверный номер"); return; }
            String n = "u" + d;
            run(() -> {
                JSONArray found = new JSONArray(api("GET", "/rest/v1/profiles?select=id&username=eq." + n, null));
                if (found.length() == 0) throw new Exception("Нет такого пользователя");
                JSONObject req = new JSONObject().put("p_user", found.getJSONObject(0).getString("id"));
                return api("POST", "/rest/v1/rpc/start_private", req.toString()).trim();
            }, id -> showChat(Long.parseLong(id), show(n)));
        }));
        LinearLayout list = scrollList(new ScrollView(this));
        root.addView(button("Обновить", v -> showChats()));
        root.addView(button("Выйти", v -> { prefs.edit().clear().commit(); showLogin(); }));
        run(() -> api("GET", "/rest/v1/chats?type=eq.private&select=id,members(user_id,profiles(username))&order=id.desc", null), r -> {
            JSONArray chats = new JSONArray(r);
            for (int i = 0; i < chats.length(); i++) {
                JSONObject chat = chats.getJSONObject(i);
                JSONArray members = chat.getJSONArray("members");
                String other = "Чат";
                for (int j = 0; j < members.length(); j++) {
                    JSONObject m = members.getJSONObject(j);
                    if (!m.getString("user_id").equals(prefs.getString("uid", "")))
                        other = show(m.getJSONObject("profiles").getString("username"));
                }
                long id = chat.getLong("id");
                String title = other;
                list.addView(button(title, v -> showChat(id, title)));
            }
        });
    }

    // ---------- переписка ----------
    void showChat(long id, String title) {
        newScreen(title);
        inChat = true;
        ScrollView scroll = new ScrollView(this);
        LinearLayout list = scrollList(scroll);
        LinearLayout bar = new LinearLayout(this);
        EditText box = input("Сообщение");
        bar.addView(box, new LinearLayout.LayoutParams(0, -2, 1));
        bar.addView(button("➤", v -> {
            String text = box.getText().toString().trim();
            if (text.isEmpty()) return;
            box.setText("");
            run(() -> api("POST", "/rest/v1/messages",
                    new JSONObject().put("chat_id", id).put("text", text).toString()),
                r -> {});
        }));
        root.addView(bar);
        poll(id, list, scroll, new long[]{0}, screen);
    }

    // проверяет новые сообщения каждые 3 секунды
    void poll(long id, LinearLayout list, ScrollView scroll, long[] last, int mine) {
        if (mine != screen) return;
        run(() -> api("GET", "/rest/v1/messages?select=id,sender_id,text&chat_id=eq." + id
                + "&id=gt." + last[0] + "&order=id.desc&limit=100", null), r -> {
            JSONArray items = new JSONArray(r);
            for (int i = items.length() - 1; i >= 0; i--) {
                JSONObject m = items.getJSONObject(i);
                if (m.getLong("id") <= last[0]) continue;
                last[0] = m.getLong("id");
                boolean own = m.getString("sender_id").equals(prefs.getString("uid", ""));
                TextView t = new TextView(this);
                t.setText(m.optString("text"));
                t.setTextSize(18);
                t.setPadding(24, 16, 24, 16);
                t.setBackgroundColor(own ? 0xFF2B5278 : 0xFF333333);
                t.setTextColor(0xFFFFFFFF);
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
                p.gravity = own ? Gravity.END : Gravity.START;
                p.setMargins(0, 6, 0, 6);
                list.addView(t, p);
            }
            if (items.length() > 0) scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
        ui.postDelayed(() -> poll(id, list, scroll, last, mine), 3000);
    }

    @Override public void onBackPressed() {
        if (inChat) showChats(); else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        net.shutdown();
        super.onDestroy();
    }
}
