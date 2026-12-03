package es.demo.avisocasa;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.Scope;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

public class Main extends Activity {
    private static final String CH = "casa";
    private static final String S = "https://www.googleapis.com/auth/tasks.readonly";
    private TextView txt;
    private Button btn;
    private boolean busy;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        var box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Math.round(24 * getResources().getDisplayMetrics().density);
        box.setPadding(p, p, p, p);
        var sc = new ScrollView(this);
        sc.addView(box);
        setContentView(sc);
        btn = new Button(this);
        btn.setText("Conectar / comprobar CASA:");
        box.addView(btn);
        txt = new TextView(this);
        txt.setTextSize(18);
        txt.setText("Conecta la cuenta que usa Gemini para Google Tasks.");
        box.addView(txt);
        nm().createNotificationChannel(new NotificationChannel(CH, "Avisos de casa", NotificationManager.IMPORTANCE_HIGH));
        btn.setOnClickListener(v -> {
            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else auth(true);
        });
        if (b == null && ok()) auth(false);
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (ok()) auth(false);
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r == 1) auth(true);
    }

    private boolean ok() { return getPreferences(0).getBoolean("ok", false); }
    private NotificationManager nm() { return getSystemService(NotificationManager.class); }

    private void auth(boolean ui) {
        if (busy) return;
        busy = true;
        btn.setEnabled(false);
        txt.setText("Consultando Google Tasks…");
        var req = AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(S))).build();
        Identity.getAuthorizationClient(this).authorize(req).addOnSuccessListener(a -> {
            if (!a.hasResolution()) run(a.getAccessToken());
            else if (!ui) end("Abre la app y vuelve a autorizar el acceso.");
            else try {
                var pi = a.getPendingIntent();
                if (pi == null) end("No se pudo abrir el permiso de Google.");
                else startIntentSenderForResult(pi.getIntentSender(), 2, null, 0, 0, 0);
            } catch (Exception e) { end("No se pudo abrir el permiso de Google."); }
        }).addOnFailureListener(e -> end("Error de autorización: " + e.getMessage()));
    }

    @Override protected void onActivityResult(int r, int c, Intent d) {
        super.onActivityResult(r, c, d);
        if (r != 2) return;
        if (c != RESULT_OK || d == null) { end("Autorización cancelada."); return; }
        try { run(Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(d).getAccessToken()); }
        catch (Exception e) { end("Error de autorización: " + e.getMessage()); }
    }

    private void run(String tok) {
        if (tok == null || tok.isEmpty()) { end("Google no devolvió un token de acceso."); return; }
        new Thread(() -> {
            try {
                var hit = new ArrayList<String>();
                for (JSONObject l : rows(tok, "/users/@me/lists?maxResults=100")) {
                    for (JSONObject t : rows(tok, "/lists/" + Uri.encode(l.getString("id")) + "/tasks?showCompleted=false&maxResults=100")) {
                        String m = Casa.msg(t.optString("title"), t.optString("status"));
                        if (!m.isEmpty()) hit.add(m);
                    }
                }
                runOnUiThread(() -> show(hit));
            } catch (Exception e) {
                runOnUiThread(() -> end("No se pudieron leer las tareas: " + e.getMessage()));
            }
        }).start();
    }

    private List<JSONObject> rows(String tok, String path) throws Exception {
        var out = new ArrayList<JSONObject>();
        String pg = "";
        do {
            var url = new URL("https://tasks.googleapis.com/tasks/v1" + path + (pg.isEmpty() ? "" : "&pageToken=" + Uri.encode(pg)));
            var c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            c.setRequestProperty("Authorization", "Bearer " + tok);
            try {
                int st = c.getResponseCode();
                if (st != 200) throw new java.io.IOException("HTTP " + st);
                StringBuilder s = new StringBuilder();
                try (var rd = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    for (String ln; (ln = rd.readLine()) != null;) s.append(ln);
                }
                var j = new JSONObject(s.toString());
                JSONArray a = j.optJSONArray("items");
                if (a != null) for (int n = 0; n < a.length(); n++) out.add(a.getJSONObject(n));
                pg = j.optString("nextPageToken", "");
            } finally { c.disconnect(); }
        } while (!pg.isEmpty());
        return out;
    }

    private void show(List<String> hit) {
        getPreferences(0).edit().putBoolean("ok", true).apply();
        if (hit.isEmpty()) { nm().cancel(1); end("No hay tareas pendientes con CASA:."); return; }
        String m = String.join("\n", hit);
        if (!nm().areNotificationsEnabled()) { end(m + "\n\nActiva las notificaciones para recibir el aviso."); return; }
        nm().notify(1, new Notification.Builder(this, CH)
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("Pendientes de casa")
            .setContentText(hit.get(0)).setStyle(new Notification.BigTextStyle().bigText(m))
            .setVisibility(Notification.VISIBILITY_PRIVATE).setAutoCancel(true).build());
        end(m);
    }

    private void end(String s) {
        busy = false;
        btn.setEnabled(true);
        txt.setText(s);
    }
}
