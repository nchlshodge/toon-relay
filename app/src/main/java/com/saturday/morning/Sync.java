package com.saturday.morning;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;

/** Links two TVs on the same home network so they share added shows, which shows are on in each block, and episode progress.
 *  Each setting and each episode position carries the time it was last changed, and the newer change wins.
 *  A TV only answers its partner: pairing makes a shared secret once (with a code shown on screen), and every sync needs that secret. */
final class Sync {
    static final int PORT = 8099;
    private static final SecureRandom RND = new SecureRandom();
    private static final int MAX_BODY = 8 * 1024 * 1024;

    static volatile Runnable onChange;
    private static volatile String pairCode;
    private static volatile long pairUntil;
    private static int pairWrong;
    private static ServerSocket server;
    private static Context app;

    static SharedPreferences sp(Context c) { return c.getApplicationContext().getSharedPreferences("sync", Context.MODE_PRIVATE); }
    static boolean linked(Context c) { SharedPreferences s = sp(c); return s.getString("secret", null) != null && s.getString("peer", null) != null; }
    static String peer(Context c) { return sp(c).getString("peer", ""); }
    static boolean on(Context c, String what) { return sp(c).getBoolean("on_" + what, true); }
    static void setOn(Context c, String what, boolean v) { sp(c).edit().putBoolean("on_" + what, v).apply(); }
    static String status(Context c) { return sp(c).getString("status", ""); }
    static void unlink(Context c) { sp(c).edit().remove("secret").remove("peer").remove("status").apply(); changed(); }
    static void tombstone(Context c, int showId) { sp(c).edit().putLong("rm_" + showId, System.currentTimeMillis()).apply(); }
    private static void changed() { Runnable r = onChange; if (r != null) r.run(); }

    private static SharedPreferences progress(Context c, String block) {
        return c.getApplicationContext().getSharedPreferences(Blocks.SATURDAY.equals(block) ? "progress" : "progress_" + block, Context.MODE_PRIVATE);
    }
    private static SharedPreferences settings(Context c) { return c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE); }

    // ---- what is shared ----

    private static boolean settingKey(String k) { return k.startsWith("on_") || k.startsWith("per_") || k.startsWith("repeat") || k.startsWith("name_"); }
    private static boolean progressKey(String k) { return k.startsWith("pos_"); }

    private static JSONObject collect(SharedPreferences s, boolean prog) throws Exception {
        JSONObject out = new JSONObject();
        for (Map.Entry<String, ?> e : s.getAll().entrySet()) {
            String k = e.getKey();
            if (!(prog ? progressKey(k) : settingKey(k))) continue;
            Object v = e.getValue();
            if (!(v instanceof Boolean) && !(v instanceof Integer) && !(v instanceof String)) continue;
            out.put(k, new JSONObject().put("v", v).put("t", s.getLong("ts_" + k, 0)));
        }
        return out;
    }

    static synchronized JSONObject snapshot(Context c) throws Exception {
        JSONObject o = new JSONObject().put("v", 1).put("shows", ShowAdder.stored(c));
        JSONObject rm = new JSONObject();
        for (Map.Entry<String, ?> e : sp(c).getAll().entrySet())
            if (e.getKey().startsWith("rm_") && e.getValue() instanceof Long) rm.put(e.getKey().substring(3), e.getValue());
        o.put("removed", rm).put("settings", collect(settings(c), false));
        JSONObject pr = new JSONObject();
        for (String b : Blocks.IDS) pr.put(b, collect(progress(c, b), true));
        return o.put("progress", pr);
    }

    private static void mergePrefs(SharedPreferences s, JSONObject in, boolean prog) {
        if (in == null) return;
        SharedPreferences.Editor ed = s.edit();
        for (Iterator<String> it = in.keys(); it.hasNext(); ) {
            String k = it.next();
            if (!(prog ? progressKey(k) : settingKey(k))) continue;
            JSONObject e = in.optJSONObject(k);
            if (e == null) continue;
            long t = e.optLong("t", 0);
            if (s.contains(k) && t <= s.getLong("ts_" + k, 0)) continue;     // ours is as new or newer
            Object v = e.opt("v");
            if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
            else if (v instanceof Integer) ed.putInt(k, (Integer) v);
            else if (v instanceof String && k.startsWith("name_")) ed.putString(k, ((String) v).length() > 24 ? ((String) v).substring(0, 24) : (String) v);
            else continue;
            ed.putLong("ts_" + k, t);
        }
        ed.apply();
    }

    private static void mergeShows(Context c, JSONObject r) throws Exception {
        SharedPreferences s = sp(c);
        JSONObject rm = r.optJSONObject("removed");
        if (rm != null) {
            SharedPreferences.Editor ed = s.edit();
            for (Iterator<String> it = rm.keys(); it.hasNext(); ) {
                String k = it.next();
                long t = rm.optLong(k, 0);
                if (t > s.getLong("rm_" + k, 0)) ed.putLong("rm_" + k, t);
            }
            ed.apply();
        }
        JSONArray local = ShowAdder.stored(c), out = new JSONArray(), remote = r.optJSONArray("shows");
        Set<Integer> ids = new HashSet<>();
        Set<String> names = new HashSet<>();
        boolean changed = false;
        for (int i = 0; i < local.length(); i++) {
            JSONObject o = local.getJSONObject(i);
            int id = o.optInt("tvmaze");
            if (s.getLong("rm_" + id, 0) > o.optLong("added", 0)) { changed = true; continue; }    // removed on the other TV
            out.put(o); ids.add(id); names.add(o.optString("name") + "|" + o.optString("service"));
        }
        if (remote != null) for (int i = 0; i < remote.length(); i++) {
            JSONObject o = remote.optJSONObject(i);
            if (o == null) continue;
            int id = o.optInt("tvmaze");
            if (id == 0 || ids.contains(id) || names.contains(o.optString("name") + "|" + o.optString("service"))) continue;
            if (s.getLong("rm_" + id, 0) > o.optLong("added", 0)) continue;                        // we removed it more recently
            out.put(o); ids.add(id); changed = true;
        }
        if (changed) ShowAdder.save(c, out);
    }

    static synchronized void merge(Context c, JSONObject r) {
        try {
            if (on(c, "shows")) mergeShows(c, r);
            if (on(c, "lineup")) mergePrefs(settings(c), r.optJSONObject("settings"), false);
            if (on(c, "progress")) {
                JSONObject p = r.optJSONObject("progress");
                if (p != null) for (String b : Blocks.IDS) mergePrefs(progress(c, b), p.optJSONObject(b), true);
            }
        } catch (Exception ignored) { }
    }

    // ---- talking to the other TV ----

    /** One JSON request to the other TV over a plain socket. (Android blocks plain http:// in its web classes for apps like this one, and this traffic never leaves the home network.) */
    private static String post(String host, String path, String key, String body, int connectMs) throws Exception {
        String h = host; int port = PORT;
        int colon = host.indexOf(':');
        if (colon > 0) { h = host.substring(0, colon); port = Integer.parseInt(host.substring(colon + 1)); }
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(h, port), connectMs);
            s.setSoTimeout(20000);
            byte[] b = body.getBytes("UTF-8");
            String head = "POST " + path + " HTTP/1.1\r\nHost: " + h + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                    + (key != null ? "\r\nX-Sync-Key: " + key : "") + "\r\nConnection: close\r\n\r\n";
            OutputStream o = s.getOutputStream();
            o.write(head.getBytes("UTF-8")); o.write(b); o.flush();
            InputStream in = s.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            String all = bo.toString("UTF-8");
            int eol = all.indexOf("\r\n"), sep = all.indexOf("\r\n\r\n");
            if (eol < 0 || sep < 0) throw new java.io.IOException("no reply");
            int code = Integer.parseInt(all.substring(0, eol).split(" ")[1]);
            String text = all.substring(sep + 4);
            if (code == 403) throw new SecurityException(text);
            if (code >= 400) throw new Exception("HTTP " + code);
            return text;
        }
    }

    private static void note(Context c, String msg) {
        String when = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT).format(new java.util.Date());
        sp(c).edit().putString("status", msg + " (" + when + ")").apply();
        changed();
    }

    /** Swap states with the other TV once. Blocks, so never call it on the main thread. */
    static String syncNow(Context c, int connectMs) {
        if (!linked(c)) return "Not linked.";
        String msg;
        try {
            String resp = post(peer(c), "/sync", sp(c).getString("secret", ""), snapshot(c).toString(), connectMs);
            merge(c, new JSONObject(resp));
            msg = "Synced";
        } catch (SecurityException e) { msg = "The other TV doesn't recognise this one. Unlink and link again.";
        } catch (java.net.ConnectException | java.net.SocketTimeoutException | java.net.NoRouteToHostException e) { msg = "Couldn't reach the other TV. Is it on?";
        } catch (Exception e) { msg = "Sync didn't work: " + e.getClass().getSimpleName(); }
        note(c, msg);
        return msg;
    }

    static void syncAsync(Context c) {
        if (!linked(c)) return;
        final Context a = c.getApplicationContext();
        new Thread(() -> syncNow(a, 3000), "sync").start();
    }

    /** Link this TV to the one showing a pairing code. Blocks. Returns null on success, else a message. */
    static String pairWith(Context c, String addr, String code) {
        addr = addr.trim();
        if (!addr.matches("[0-9.]{7,15}(:[0-9]{2,5})?")) return "Type the other TV's address, like 192.168.1.20.";
        try {
            String resp = post(addr, "/pair", null, new JSONObject().put("code", code.trim()).toString(), 4000);
            String secret = new JSONObject(resp).optString("secret", "");
            if (secret.isEmpty()) return "The other TV didn't accept that.";
            sp(c).edit().putString("secret", secret).putString("peer", addr).apply();
            changed();
            syncNow(c, 4000);
            return null;
        } catch (SecurityException e) { return "That code doesn't match, or the other TV isn't showing its code.";
        } catch (java.net.ConnectException | java.net.SocketTimeoutException | java.net.NoRouteToHostException e) { return "Couldn't reach that address. Check it on the other TV's Link screen.";
        } catch (Exception e) { return "Couldn't link: " + e.getClass().getSimpleName(); }
    }

    // ---- being reachable ----

    static String openPairing() {
        pairCode = String.format("%06d", RND.nextInt(1000000));
        pairUntil = System.currentTimeMillis() + 10 * 60_000L;
        pairWrong = 0;
        return pairCode;
    }
    static void closePairing() { pairCode = null; }

    /** Start the listener (once). It only does anything for a paired TV or while a Link screen is showing a code. */
    static synchronized void ensureServer(Context c) {
        app = c.getApplicationContext();
        if (server != null && !server.isClosed()) return;
        try {
            ServerSocket s = new ServerSocket();
            s.setReuseAddress(true);
            s.bind(new InetSocketAddress(PORT));
            server = s;
            Thread t = new Thread(() -> loop(s), "sync-server");
            t.setDaemon(true); t.start();
        } catch (Exception ignored) { }
    }

    private static void loop(ServerSocket s) {
        while (!s.isClosed()) {
            try {
                final Socket sock = s.accept();
                sock.setSoTimeout(15000);
                Thread t = new Thread(() -> handle(sock), "sync-conn");
                t.setDaemon(true); t.start();
            } catch (Exception e) { if (s.isClosed()) return; }
        }
    }

    private static void handle(Socket sock) {
        try (Socket s = sock) {
            InputStream in = s.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b, last4 = 0;
            while ((b = in.read()) >= 0) {
                head.write(b); last4 = (last4 << 8) | b;
                if (last4 == 0x0D0A0D0A) break;
                if (head.size() > 8192) return;
            }
            String[] lines = head.toString("UTF-8").split("\r\n");
            String[] rl = lines[0].split(" ");
            int len = 0; String key = "";
            for (String l : lines) {
                String low = l.toLowerCase();
                if (low.startsWith("content-length:")) len = Integer.parseInt(l.substring(15).trim());
                else if (low.startsWith("x-sync-key:")) key = l.substring(11).trim();
            }
            if (len < 0 || len > MAX_BODY) { reply(s, 413, "{}"); return; }
            byte[] body = new byte[len];
            for (int off = 0; off < len; ) { int n = in.read(body, off, len - off); if (n < 0) return; off += n; }
            String ip = s.getInetAddress().getHostAddress();
            if (rl.length < 2 || !"POST".equals(rl[0])) { reply(s, 404, "{}"); return; }
            if ("/pair".equals(rl[1])) reply(s, pairReply(ip, new String(body, "UTF-8")));
            else if ("/sync".equals(rl[1])) {
                Context c = app;
                String secret = c == null ? null : sp(c).getString("secret", null);
                if (secret == null || !java.security.MessageDigest.isEqual(secret.getBytes("UTF-8"), key.getBytes("UTF-8"))) { reply(s, 403, "{\"ok\":false}"); return; }
                if (!ip.equals(sp(c).getString("peer", ""))) sp(c).edit().putString("peer", ip).apply();   // keep up if its address changed
                merge(c, new JSONObject(new String(body, "UTF-8")));
                String out = snapshot(c).toString();
                note(c, "Synced");
                reply(s, 200, out);
            } else reply(s, 404, "{}");
        } catch (Exception ignored) { }
    }

    private static synchronized Object[] pairReply(String ip, String body) throws Exception {
        Context c = app;
        String code = pairCode;
        if (c == null || code == null || System.currentTimeMillis() > pairUntil || pairWrong >= 5) return new Object[]{403, "{\"ok\":false}"};
        if (!code.equals(new JSONObject(body).optString("code"))) { pairWrong++; return new Object[]{403, "{\"ok\":false}"}; }
        String secret = new java.math.BigInteger(160, RND).toString(16);
        sp(c).edit().putString("secret", secret).putString("peer", ip).apply();
        pairCode = null;
        changed();
        return new Object[]{200, new JSONObject().put("ok", true).put("secret", secret).toString()};
    }

    private static void reply(Socket s, Object[] r) throws Exception { reply(s, (Integer) r[0], (String) r[1]); }

    private static void reply(Socket s, int code, String text) throws Exception {
        byte[] b = text.getBytes("UTF-8");
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                + "\r\nConnection: close\r\n\r\n";
        OutputStream o = s.getOutputStream();
        o.write(h.getBytes("UTF-8")); o.write(b); o.flush();
    }
}
