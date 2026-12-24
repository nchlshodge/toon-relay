package com.saturday.morning;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Reads catalog.json (same file tools/catalog.py builds). An override in the app's external
 *  files dir wins over the copy bundled in assets, so the catalog can be updated with adb push. */
final class Catalog {
    static final class Service {
        String name, pkg;
        String[] uris;
        String[] click = new String[0];   // button labels to press after launch, e.g. "Resume"
        int padding = -1;                 // extra minutes on top of the runtime for the timer (ads); -1 = default
        String profileName;               // pick this profile by name (otherwise the first tile)
        boolean relaunch;                 // send the link again after the profile is picked
        String endText;                   // on-screen text (lowercase) that means the episode is over, e.g. Tubi's "next episode"
        boolean profile;                  // service shows a "Who's watching?" screen
        int tapX = -1, tapY = -1;         // for screens the helper can't read: tap here if playback hasn't started
    }
    static final class Episode { int s, e, runtime; String name, linkId; }
    static final class Show {
        int id, runtime;
        String name, showLink;
        boolean resume;                   // launch the show page and press Resume (Prime Video)
        Service svc;
        List<Episode> eps = new ArrayList<>();
    }

    final List<Show> shows = new ArrayList<>();

    static Catalog load(Context ctx) throws Exception {
        File ext = new File(ctx.getExternalFilesDir(null), "catalog.json");
        InputStream in = ext.exists() ? new FileInputStream(ext) : ctx.getAssets().open("catalog.json");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        in.close();
        JSONObject root = new JSONObject(out.toString("UTF-8"));
        JSONArray base = root.getJSONArray("shows");
        JSONArray added = ShowAdder.stored(ctx);   // shows the family added from a phone
        for (int i = 0; i < added.length(); i++) base.put(added.get(i));
        Catalog c = parse(root);
        Prefs pf = new Prefs(ctx);
        for (Show sh : c.shows) {
            String learned = pf.profile(sh.svc.name);
            if (learned != null) sh.svc.profileName = learned;   // the family's own choice wins
        }
        return c;
    }

    static Catalog parse(JSONObject root) throws Exception {
        Catalog c = new Catalog();
        Map<String, Service> services = new HashMap<>();
        JSONObject sj = root.getJSONObject("services");
        for (java.util.Iterator<String> it = sj.keys(); it.hasNext(); ) {
            String name = it.next();
            JSONObject o = sj.getJSONObject(name);
            Service s = new Service();
            s.name = name;
            s.pkg = o.getString("package");
            s.uris = strings(o.getJSONArray("uris"));
            if (o.has("click")) s.click = strings(o.getJSONArray("click"));
            s.profile = o.optBoolean("profile", false);
            s.relaunch = o.optBoolean("relaunch", false);
            s.profileName = o.isNull("profile_name") ? null : o.optString("profile_name", null);
            s.padding = o.optInt("padding", -1);
            s.endText = o.isNull("end_text") ? null : o.optString("end_text", null);
            if (o.has("tap")) { JSONArray t = o.getJSONArray("tap"); s.tapX = t.getInt(0); s.tapY = t.getInt(1); }
            services.put(name, s);
        }
        JSONArray shows = root.getJSONArray("shows");
        for (int i = 0; i < shows.length(); i++) {
            JSONObject o = shows.getJSONObject(i);
            Show sh = new Show();
            sh.id = o.getInt("tvmaze");
            sh.name = o.getString("name");
            sh.svc = services.get(o.getString("service"));
            sh.runtime = o.optInt("runtime", 22);
            sh.resume = "resume".equals(o.optString("mode"));
            sh.showLink = o.isNull("show_link") ? null : o.optString("show_link", null);
            JSONArray eps = o.optJSONArray("episodes");
            if (eps != null) for (int j = 0; j < eps.length(); j++) {
                JSONObject e = eps.getJSONObject(j);
                Episode ep = new Episode();
                ep.s = e.getInt("s"); ep.e = e.getInt("e");
                ep.name = e.optString("name");
                ep.runtime = e.optInt("runtime", sh.runtime);
                JSONObject link = e.isNull("link") ? null : e.optJSONObject("link");
                ep.linkId = link == null ? null : link.optString("id", null);
                sh.eps.add(ep);
            }
            if (sh.svc != null) c.shows.add(sh);
        }
        return c;
    }

    private static String[] strings(JSONArray a) throws Exception {
        String[] r = new String[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = a.getString(i);
        return r;
    }
}
