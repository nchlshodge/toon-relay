package com.saturday.morning;

import android.content.Context;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A tiny web page the TV serves on the home network while the "Add a show" screen is open, so a phone can paste a link.
 *  Guarded by a 4-digit code shown on the TV; locked out after five wrong tries. Nothing is served when the screen is closed. */
final class AddServer {
    interface Listener { void changed(String message); }

    private final Context ctx;
    private final Listener listener;
    private ServerSocket server;
    private volatile boolean running;
    final String code;
    private int wrong;
    private volatile String state = "idle", message = "";
    private volatile int done, total;
    private volatile Runnable onDone;
    void onDone(Runnable r) { onDone = r; }

    AddServer(Context c, Listener l) {
        ctx = c.getApplicationContext(); listener = l;
        code = String.format("%04d", new SecureRandom().nextInt(10000));
    }

    int port() { return server == null ? 0 : server.getLocalPort(); }

    boolean start() {
        for (int p = 8080; p < 8090; p++) {
            try {
                server = new ServerSocket();
                server.setReuseAddress(true);
                server.bind(new InetSocketAddress(p));
                running = true;
                Thread t = new Thread(this::loop, "add-server");
                t.setDaemon(true); t.start();
                return true;
            } catch (Exception e) { try { server.close(); } catch (Exception ignored) { } }
        }
        return false;
    }

    void stop() { running = false; try { if (server != null) server.close(); } catch (Exception ignored) { } }

    private void loop() {
        while (running) {
            try {
                final Socket s = server.accept();
                s.setSoTimeout(8000);
                Thread t = new Thread(() -> handle(s), "add-conn");
                t.setDaemon(true); t.start();
            } catch (Exception e) { if (!running) return; }
        }
    }

    private void handle(Socket s) {
        try (Socket sock = s) {
            InputStream in = sock.getInputStream();
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b, last4 = 0;
            while ((b = in.read()) >= 0) {
                head.write(b);
                last4 = (last4 << 8) | b;
                if (last4 == 0x0D0A0D0A) break;
                if (head.size() > 8192) { send(sock.getOutputStream(), 413, "text/plain", "Too large"); return; }
            }
            String[] lines = head.toString("UTF-8").split("\r\n");
            String[] rl = lines[0].split(" ");
            if (rl.length < 2) return;
            int len = 0;
            for (String ln : lines) if (ln.toLowerCase().startsWith("content-length:")) len = Integer.parseInt(ln.substring(15).trim());
            if (len > 8192) { send(sock.getOutputStream(), 413, "text/plain", "Too large"); return; }
            byte[] body = new byte[len];
            for (int off = 0, n; off < len && (n = in.read(body, off, len - off)) > 0; ) off += n;
            String path = rl[1].split("\\?")[0];
            OutputStream out = sock.getOutputStream();
            String target = rl[1];
            if (rl[0].equals("GET") && (path.equals("/") || target.startsWith("/http") || target.contains("link="))) {
                String pre = "";
                if (target.startsWith("/http")) pre = target.substring(1);
                else { int q = target.indexOf("link="); if (q >= 0) pre = URLDecoder.decode(target.substring(q + 5).split("&")[0], "UTF-8"); }
                send(out, 200, "text/html; charset=utf-8", PAGE.replace("</textarea>", esc(pre) + "</textarea>")
                        .replace("> Saturday Morning</label>", "> " + esc(Blocks.name(ctx, Blocks.SATURDAY)) + "</label>")
                        .replace("> After School</label>", "> " + esc(Blocks.name(ctx, Blocks.AFTER)) + "</label>")
                        .replace("> Late Night</label>", "> " + esc(Blocks.name(ctx, Blocks.LATE)) + "</label>"));
            }
            else if (rl[0].equals("GET") && path.equals("/job")) send(out, 200, "application/json", job().toString());
            else if (rl[0].equals("POST") && path.equals("/search")) send(out, 200, "application/json", search(form(new String(body, "UTF-8"))).toString());
            else if (rl[0].equals("POST") && path.equals("/done")) send(out, 200, "application/json", finish(form(new String(body, "UTF-8"))).toString());
            else if (rl[0].equals("POST") && path.equals("/add")) send(out, 200, "application/json", add(form(new String(body, "UTF-8"))).toString());
            else send(out, 404, "text/plain", "Not found");
        } catch (Exception ignored) { }
    }

    private static String esc(String t) {
        return t.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private JSONObject job() {
        try { return new JSONObject().put("state", state).put("message", message).put("done", done).put("total", total); }
        catch (Exception e) { return new JSONObject(); }
    }

    private synchronized JSONObject search(Map<String, String> f) throws Exception {
        if (wrong >= 5 || !code.equals(f.get("code"))) {
            wrong++;
            return new JSONObject().put("ok", false).put("message", "That code doesn't match the one on the TV.");
        }
        String sv = f.get("service") == null ? "tubi" : f.get("service");
        try { return new JSONObject().put("ok", true).put("results", sv.equals("tubi") ? ShowAdder.searchTubi(f.get("q")) : ShowAdder.searchByName(f.get("q"), sv)); }
        catch (ShowAdder.Fail e) { return new JSONObject().put("ok", false).put("message", e.getMessage()); }
        catch (Exception e) { return new JSONObject().put("ok", false).put("message", "Could not search right now. Try again, or paste a link."); }
    }

    private synchronized JSONObject finish(Map<String, String> f) throws Exception {
        if (wrong >= 5 || !code.equals(f.get("code"))) return new JSONObject().put("ok", false).put("message", "That code doesn't match the one on the TV.");
        Runnable r = onDone;
        if (r != null) r.run();
        return new JSONObject().put("ok", true);
    }

    private synchronized JSONObject add(Map<String, String> f) throws Exception {
        if (wrong >= 5) return new JSONObject().put("ok", false).put("message", "Too many wrong codes. Close and reopen this screen on the TV.");
        if (!code.equals(f.get("code"))) {
            wrong++;
            return new JSONObject().put("ok", false).put("message", wrong >= 5 ? "Too many wrong codes. Close and reopen this screen on the TV."
                    : "That code doesn't match the one on the TV.");
        }
        if ("working".equals(state)) return new JSONObject().put("ok", false).put("message", "Still adding the last show. One moment.");
        String link = f.get("link");
        String service = f.get("service") == null ? "" : f.get("service");
        if (!service.equals("tubi") && !service.equals("paramount") && !service.equals("disney") && !service.equals("max") && !service.equals("prime") && !service.equals("netflix")) return new JSONObject().put("ok", false).put("message", "Pick a streaming service first.");
        String nm = f.get("name") == null ? "" : f.get("name").trim().toLowerCase();
        if ((link == null || link.trim().isEmpty()) && !nm.isEmpty() && !service.equals("paramount"))
            return new JSONObject().put("ok", false).put("message", ShowAdder.serviceName(service) + " needs a link. In the " + ShowAdder.serviceName(service) + " app, open the show, tap Share, then Copy link.");
        if ((link == null || link.trim().isEmpty()) && !nm.isEmpty()) {
            String slug = nm.replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
            if (!slug.isEmpty() && slug.length() < 80) link = "https://www.paramountplus.com/shows/" + slug + "/";
        }
        if (link == null || link.trim().isEmpty()) return new JSONObject().put("ok", false).put("message", "Paste a link or type the show's name first.");
        if (service.equals("prime") && !nm.isEmpty() && !link.contains("#n=")) {
            try { link = link.trim() + "#n=" + java.net.URLEncoder.encode(f.get("name").trim(), "UTF-8"); } catch (Exception ignored) { }
        }
        final String fl = link;
        final List<String> blocks = new ArrayList<>();
        for (String b : Blocks.IDS) if ("1".equals(f.get("b_" + b))) blocks.add(b);
        state = "working"; message = ""; done = 0; total = 0;
        Thread t = new Thread(() -> {
            try {
                String r = ShowAdder.add(ctx, fl, service, blocks, (d, n) -> { done = d; total = n; });
                String[] p = r.split("\\|");
                message = "Added " + p[0] + " (" + p[1] + " episodes).";
                state = "done";
            } catch (ShowAdder.Fail e) { message = e.getMessage(); state = "error";
            } catch (Exception e) { message = "Something went wrong. Try again."; state = "error"; }
            listener.changed(state.equals("done") ? message : "");
        }, "add-show");
        t.setDaemon(true); t.start();
        return new JSONObject().put("ok", true);
    }

    private static Map<String, String> form(String s) throws Exception {
        Map<String, String> m = new HashMap<>();
        for (String kv : s.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) m.put(URLDecoder.decode(kv.substring(0, i), "UTF-8"), URLDecoder.decode(kv.substring(i + 1), "UTF-8"));
        }
        return m;
    }

    private static void send(OutputStream out, int code, String type, String text) throws Exception {
        byte[] b = text.getBytes("UTF-8");
        String h = "HTTP/1.1 " + code + (code == 200 ? " OK" : " Error") + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + b.length + "\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n";
        out.write(h.getBytes("UTF-8")); out.write(b); out.flush();
    }

    private static final String PAGE = "<!doctype html><html lang=en><head><meta charset=utf-8>"
        + "<meta name=viewport content='width=device-width,initial-scale=1'><title>Toon Relay</title><style>"
        + "body{margin:0;background:#190B37;color:#FFF7DD;font:18px/1.4 -apple-system,Roboto,Arial,sans-serif;padding:24px}"
        + "main{max-width:480px;margin:0 auto}h1{font-size:30px;margin:0 0 4px}h1 b{color:#FFE52E;font-style:italic}"
        + "p{color:#D4C6E8;margin:6px 0 18px}label{display:block;font-weight:700;margin:16px 0 6px}"
        + "textarea,input[type=text],input[type=tel]{width:100%;box-sizing:border-box;padding:14px;border-radius:12px;border:2px solid #4C376C;background:#2A1B4A;color:#FFF7DD;font-size:18px}"
        + ".b{display:flex;align-items:center;gap:10px;padding:10px 0;font-weight:400;margin:0}.b input{width:24px;height:24px}"
        + "button{width:100%;margin-top:22px;padding:16px;border:0;border-radius:14px;background:#FFE52E;color:#13072D;font-size:20px;font-weight:800}"
        + "button:disabled{opacity:.5}#m{margin-top:18px;padding:14px;border-radius:12px;background:#2A1B4A;display:none}"
        + ".e{color:#FFB0A0}.v{display:flex;align-items:center;gap:10px;padding:12px 14px;margin:8px 0;border:2px solid #4C376C;border-radius:12px;background:#2A1B4A;font-weight:700}.v input{width:22px;height:22px}.v i{font-weight:400;color:#D4C6E8;font-size:14px}.off{opacity:.45}.o{color:#7CF0C0}button.s{background:#2A1B4A;color:#FFF7DD;border:2px solid #4C376C;margin-top:12px}</style></head><body><main>"
        + "<h1>TOON <b>RELAY</b></h1><p>Add a show to your TV. Toon Relay doesn't provide any shows; it only plays shows from streaming services you already pay for or use. Open the Tubi, Paramount+, Disney+, Max, Prime Video or Netflix app (or website), find the show, and use Share, then Copy link. Then paste it below.</p>"
        + "<label for=c>Code on the TV</label><input id=c type=tel inputmode=numeric maxlength=4 autocomplete=off>"
        + "<label for=l>Link to the show</label><textarea id=l rows=3 autocapitalize=off autocorrect=off spellcheck=false placeholder='Paste the link you copied'></textarea>"
        + "<label>Which streaming service?</label><div id=sv>"
        + "<label class=v><input type=radio name=s value=tubi> Tubi</label>"
        + "<label class=v><input type=radio name=s value=paramount> Paramount+</label>"
        + "<label class=v><input type=radio name=s value=disney> Disney+</label>"
        + "<label class=v><input type=radio name=s value=max> Max</label>"
        + "<label class=v><input type=radio name=s value=netflix> Netflix</label>"
        + "<label class=v><input type=radio name=s value=prime> Prime Video</label></div>"
        + "<div id=nw><label for=n id=nl>Or type the show's name</label><input id=n type=text autocapitalize=words placeholder='Danny Phantom'></div>"
        + "<label>Add it to</label>"
        + "<label class=b><input type=checkbox id=b_saturday checked> Saturday Morning</label>"
        + "<label class=b><input type=checkbox id=b_after> After School</label>"
        + "<label class=b><input type=checkbox id=b_late> Late Night</label>"
        + "<button id=go>Add show</button><button id=fin class=s>Done</button><div id=m></div>"
        + "<script>var $=function(i){return document.getElementById(i)},go=$('go'),m=$('m');"
        + "function sv(){var r=document.querySelector('input[name=s]:checked');return r?r.value:''}"
        + "document.getElementById('sv').onchange=function(){"
        + "$('l').placeholder='Paste the link, or type the name below'};"
        + "function results(list){m.style.display='block';m.className='';m.textContent='';var h=document.createElement('div');"
        + "h.textContent=list.length?'Tap the show you mean:':'No shows found. Try different words.';m.appendChild(h);"
        + "list.forEach(function(r){var b=document.createElement('button');b.className='s r';b.textContent=r.title+(r.year?' ('+r.year+')':'');"
        + "b.onclick=function(){$('l').value=r.link;$('n').value=sv()=='prime'?r.title:'';m.style.display='none';go.click()};m.appendChild(b)})}"
        + "function say(t,c){m.style.display='block';m.className=c||'';m.textContent=t}"
        + "function poll(){fetch('/job').then(function(r){return r.json()}).then(function(j){"
        + "if(j.state=='working'){say(j.total?'Finding episodes... '+j.done+' of '+j.total:'Looking up the show...');setTimeout(poll,700)}"
        + "else if(j.state=='done'){say(j.message+' On the TV, press Done when you are finished.','o');go.disabled=false;$('l').value=''}"
        + "else{say(j.message,'e');go.disabled=false}}).catch(function(){setTimeout(poll,1500)})}"
        + "go.onclick=function(){if(!$('l').value.trim()&&$('n').value.trim()&&sv()!=''){go.disabled=true;say('Searching...');fetch('/search',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'service='+sv()+'&code='+encodeURIComponent($('c').value)+'&q='+encodeURIComponent($('n').value)}).then(function(r){return r.json()}).then(function(j){go.disabled=false;if(j.ok)results(j.results);else say(j.message,'e')}).catch(function(){go.disabled=false;say('Could not reach the TV.','e')});return}go.disabled=true;say('Sending...');"
        + "var b='service='+sv()+'&code='+encodeURIComponent($('c').value)+'&link='+encodeURIComponent($('l').value)+'&name='+encodeURIComponent($('n').value)"
        + "+'&b_saturday='+($('b_saturday').checked?1:0)+'&b_after='+($('b_after').checked?1:0)+'&b_late='+($('b_late').checked?1:0);"
        + "fetch('/add',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:b})"
        + ".then(function(r){return r.json()}).then(function(j){if(j.ok)poll();else{say(j.message,'e');go.disabled=false}})"
        + ".catch(function(){say('Could not reach the TV. Is your phone on the same Wi-Fi?','e');go.disabled=false})};"
        + "$('fin').onclick=function(){fetch('/done',{method:'POST',headers:{'Content-Type':'application/x-www-form-urlencoded'},body:'code='+encodeURIComponent($('c').value)})"
        + ".then(function(r){return r.json()}).then(function(j){if(j.ok){say('All set. The TV is back on Parent settings. You can close this page.','o');go.disabled=true;$('fin').disabled=true}else say(j.message,'e')})"
        + ".catch(function(){say('Could not reach the TV.','e')})};"
        + "</script></main></body></html>";
}
