package com.saturday.morning;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a pasted streaming link into a show with its episodes, and keeps the shows a family added.
 *  Only Tubi links can be looked up so far: Tubi lists a series' episodes publicly, with no sign-in. */
final class ShowAdder {
    static final class Fail extends Exception { Fail(String m) { super(m); } }
    interface Progress { void at(int done, int total); }

    private static final String API = "https://uapi.adrise.tv/cms/";
    private static final String Q = "deviceId=00000000-0000-0000-0000-000000000000&platform=web";
    private static final Pattern TUBI_ID = Pattern.compile("tubitv\\.com/(?:[a-z]{2}-[a-z]{2}/)?(?:series|tv-shows|video|movies)/(\\d+)");

    static File file(Context c) { return new File(c.getFilesDir(), "added_shows.json"); }

    /** The shows added so far, as stored. */
    static synchronized JSONArray stored(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return new JSONArray();
            return new JSONArray(read(new FileInputStream(f)));
        } catch (Exception e) { return new JSONArray(); }
    }

    static synchronized void save(Context c, JSONArray a) throws Exception {
        File tmp = new File(c.getFilesDir(), "added_shows.tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) { o.write(a.toString().getBytes("UTF-8")); }
        if (!tmp.renameTo(file(c))) throw new Fail("Could not save the show.");
    }

    static synchronized void remove(Context c, int id) {
        try {
            JSONArray a = stored(c), keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).optInt("tvmaze") != id) keep.put(a.get(i));
            save(c, keep);
            Sync.tombstone(c, id);
        } catch (Exception ignored) { }
    }

    /** Looks the link up, stores the show, and switches it on in the chosen blocks (and off in the rest). Returns its name. */
    static String add(Context c, String link, String service, List<String> blocks, Progress p) throws Exception {
        link = link == null ? "" : link.trim();
        Matcher um = Pattern.compile("https?://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE).matcher(link);
        if (um.find()) link = um.group();          // a Share button may add words around the address
        else if (link.toLowerCase().startsWith("tubitv.com") || link.toLowerCase().startsWith("www.")) link = "https://" + link;
        if (link.length() > 600) throw new Fail("That link is too long.");
        String low = link.toLowerCase();
        boolean isPara = low.contains("paramountplus.com") || low.contains("paramount-us.smart.link");
        boolean isTubi = TUBI_ID.matcher(link).find();
        boolean isDisney = low.contains("disneyplus.com") || low.contains("disneyplus.app.link");
        boolean isMax = Pattern.compile("(^|[/.])(hbomax|max)\\.com").matcher(low).find();
        boolean isPrime = low.contains("primevideo.com") || low.contains("amazon.") || low.contains("//a.co/") || low.contains("amzn.to") || low.contains("amzn.com");
        boolean isNetflix = low.contains("netflix.com");
        String detected = isPara ? "paramount" : isTubi ? "tubi" : isDisney ? "disney" : isMax ? "max" : isPrime ? "prime" : isNetflix ? "netflix" : null;
        if (service != null && !service.isEmpty() && detected != null && !detected.equals(service))
            throw new Fail("That is a " + serviceName(detected) + " link, but " + serviceName(service) + " is selected. Pick " + serviceName(detected) + " above.");
        if (isPara) return addParamount(c, link, blocks, p);
        if (isDisney) return addDisney(c, link, blocks, p);
        if (isMax) return addMax(c, link, blocks, p);
        if (isPrime) return addPrime(c, link, blocks);
        if (isNetflix) return addNetflix(c, link, blocks, p);
        Matcher m = TUBI_ID.matcher(link);
        if (!m.find()) {
            String l = low;
            throw new Fail("Paste a link to a show on Tubi, Paramount+, Disney+, Max, Prime Video or Netflix.");
        }
        JSONObject first = get(API + "content?content_id=" + m.group(1) + "&" + Q);
        String type = first.optString("detailed_type");
        String sid;
        if ("series".equals(type)) sid = first.optString("id");
        else if ("episode".equals(type)) sid = first.optString("series_id");
        else throw new Fail("That looks like a movie. Paste the link to a TV show.");
        if (sid.isEmpty()) throw new Fail("Could not find that show.");
        int showId = Integer.parseInt(sid);

        Catalog existing = Catalog.load(c);
        for (Catalog.Show s : existing.shows) if (s.id == showId) throw new Fail(s.name + " is already added.");

        JSONObject series = "series".equals(type) ? first : get(API + "content?content_id=" + sid + "&" + Q);
        String name = series.optString("title", series.optString("series_title", "")).trim();
        if (name.isEmpty()) name = first.optString("series_title", "New show");

        JSONObject seasons = get(API + "series/" + sid + "/episodes?" + Q).optJSONObject("episodes_by_season");
        if (seasons == null || seasons.length() == 0) throw new Fail("Tubi has no episodes listed for " + name + ".");
        final List<int[]> order = new ArrayList<>();   // {season, episode number, id}
        for (java.util.Iterator<String> it = seasons.keys(); it.hasNext(); ) {
            String sk = it.next();
            JSONArray arr = seasons.getJSONArray(sk);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject e = arr.getJSONObject(i);
                order.add(new int[]{Integer.parseInt(sk), e.getInt("num"), e.getInt("id")});
            }
        }
        if (order.size() > 400) throw new Fail("That show has too many episodes to add.");
        Collections.sort(order, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);

        // Episode titles and lengths, six at a time.
        final String[] names = new String[order.size()];
        final int[] mins = new int[order.size()];
        final AtomicInteger done = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(6);
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < order.size(); i++) {
            final int idx = i;
            fs.add(pool.submit(() -> {
                try {
                    JSONObject e = get(API + "content?content_id=" + order.get(idx)[2] + "&" + Q);
                    names[idx] = cleanTitle(e.optString("title"));
                    mins[idx] = Math.round(e.optInt("duration", 0) / 60f);
                } catch (Exception ignored) { }
                if (p != null) p.at(done.incrementAndGet(), order.size());
            }));
        }
        for (Future<?> f : fs) f.get();
        pool.shutdown();

        int n = order.size();
        int[] se = new int[n], ep = new int[n]; String[] ids = new String[n];
        for (int i = 0; i < n; i++) { se[i] = order.get(i)[0]; ep[i] = order.get(i)[1]; ids[i] = String.valueOf(order.get(i)[2]); }
        return store(c, showId, name, "tubi", se, ep, ids, names, mins, blocks);
    }

    private static final Pattern PARA_SLUG = Pattern.compile("shows/([a-z0-9][a-z0-9-]*)");

    /** Paramount+ share links look like paramount-us.smart.link/xxxx?deeplink=shows%2Fdanny-phantom%2F%23open, or a normal paramountplus.com/shows/... page. */
    private static String addParamount(Context c, String link, List<String> blocks, Progress p) throws Exception {
        String t = link;
        int d = t.indexOf("deeplink=");
        if (d >= 0) {
            t = t.substring(d + 9);
            int amp = t.indexOf('&'); if (amp >= 0) t = t.substring(0, amp);
            t = java.net.URLDecoder.decode(t, "UTF-8");
        }
        Matcher m = PARA_SLUG.matcher(t.toLowerCase());
        if (!m.find()) throw new Fail("Could not read that Paramount+ link. In the app, open the show and use Share, then Copy link.");
        String slug = m.group(1);
        if (slug.equals("video")) throw new Fail("That is a link to one episode. Share the show's own page instead.");

        List<JSONObject> eps = new ArrayList<>();
        for (int season = 1; season <= 40; season++) {
            JSONObject r = get("https://www.paramountplus.com/shows/" + slug + "/xhr/episodes/page/0/size/100/xs/0/season/" + season + "/").optJSONObject("result");
            JSONArray data = r == null ? null : r.optJSONArray("data");
            if (data == null || data.length() == 0) { if (season == 1) throw new Fail("Could not find that show on Paramount+. Check the spelling, or use its share link."); break; }
            for (int i = 0; i < data.length(); i++) eps.add(data.getJSONObject(i));
            if (p != null) p.at(eps.size(), eps.size());
        }
        int n = eps.size();
        String name = eps.get(0).optString("series_title", slug).trim();
        int showId;
        try { showId = Integer.parseInt(eps.get(0).optString("show_id")); }
        catch (Exception e) { showId = 1_000_000_000 + Math.abs(slug.hashCode() % 1_000_000_000); }
        Catalog existing = Catalog.load(c);
        for (Catalog.Show s : existing.shows) if (s.id == showId) throw new Fail(s.name + " is already added.");
        int[] se = new int[n], ep = new int[n], mins = new int[n]; String[] ids = new String[n], names = new String[n];
        for (int i = 0; i < n; i++) {
            JSONObject e = eps.get(i);
            se[i] = Integer.parseInt(e.optString("season_number", "1")); ep[i] = Integer.parseInt(e.optString("episode_number", String.valueOf(i + 1)));
            ids[i] = e.getString("content_id");
            names[i] = e.optString("label", "").trim();
            Matcher dm = Pattern.compile("(\\d+)").matcher(e.optString("duration", ""));
            mins[i] = dm.find() ? Integer.parseInt(dm.group(1)) : 0;
        }
        return store(c, showId, name, "paramount", se, ep, ids, names, mins, blocks);
    }

    private static final Pattern UUID_P = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
    private static final Pattern EP_TITLE = Pattern.compile("^S(\\d+):E(\\d+)\\s*(.*)$");
    private static final String CHROME = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36";

    /** Disney+ share links hold the show's (or an episode's) id. Its public web page lists the episodes, one season at a time. */
    private static String addDisney(Context c, String link, List<String> blocks, Progress p) throws Exception {
        Matcher um = UUID_P.matcher(link.toLowerCase());
        if (!um.find()) throw new Fail("Could not read that Disney+ link. In the app, open the show, tap Share, then Copy link.");
        String base = "https://www.disneyplus.com/browse/entity-" + um.group();
        JSONObject first = disneyPage(base);
        JSONObject mc = null;
        JSONArray main = first.getJSONObject("props").getJSONObject("pageProps").getJSONObject("stitchDocument").getJSONArray("mainContent");
        for (int i = 0; i < main.length(); i++) if ("Episodes".equals(main.getJSONObject(i).optString("_type"))) mc = main.getJSONObject(i);
        if (mc == null) throw new Fail("That looks like a movie. Share a link to a TV show.");
        String slug = first.optJSONObject("query") == null ? "" : first.getJSONObject("query").optString("slug", "");
        String showUrl = slug.startsWith("entity-") ? "https://www.disneyplus.com/browse/" + slug : base;
        String name = mc.optString("seriesTitle", "").trim();
        if (name.isEmpty()) throw new Fail("Could not read that show's name.");
        int showId = 1_000_000_000 + Math.abs(showUrl.hashCode() % 1_000_000_000);
        Catalog existing = Catalog.load(c);
        for (Catalog.Show s : existing.shows)
            if (s.id == showId || (s.name.equalsIgnoreCase(name) && s.svc != null && s.svc.name.equals("disney"))) throw new Fail(s.name + " is already added.");

        // Season id -> episode cards. The page already holds the selected season and one more; fetch the rest.
        java.util.LinkedHashMap<String, JSONArray> bySeason = new java.util.LinkedHashMap<>();
        JSONArray seasons = mc.optJSONArray("seasons");
        String sel = mc.optString("selectedSeasonId", "");
        if (!sel.isEmpty()) bySeason.put(sel, mc.getJSONArray("episodes"));
        JSONArray seo = mc.optJSONArray("seoSeasons");
        for (int i = 0; seo != null && i < seo.length(); i++) {
            JSONObject o = seo.getJSONObject(i);
            if (!bySeason.containsKey(o.optString("seasonId")) && o.optJSONArray("episodes") != null) bySeason.put(o.getString("seasonId"), o.getJSONArray("episodes"));
        }
        List<String> seasonIds = new ArrayList<>();
        for (int i = 0; seasons != null && i < seasons.length(); i++) seasonIds.add(seasons.getJSONObject(i).getString("id"));
        if (seasonIds.isEmpty()) seasonIds.addAll(bySeason.keySet());
        if (seasonIds.isEmpty()) seasonIds.add("only");
        if (bySeason.isEmpty()) bySeason.put("only", mc.getJSONArray("episodes"));
        int k = 0;
        for (String sid : seasonIds) {
            k++;
            if (!bySeason.containsKey(sid)) {
                JSONObject pg = disneyPage(showUrl + "?season=" + sid);
                JSONArray m2 = pg.getJSONObject("props").getJSONObject("pageProps").getJSONObject("stitchDocument").getJSONArray("mainContent");
                for (int i = 0; i < m2.length(); i++)
                    if ("Episodes".equals(m2.getJSONObject(i).optString("_type"))) bySeason.put(sid, m2.getJSONObject(i).getJSONArray("episodes"));
            }
            if (p != null) p.at(k, seasonIds.size());
        }
        List<int[]> order = new ArrayList<>(); List<String> ids = new ArrayList<>(), titles = new ArrayList<>();
        int seasonNo = 0;
        for (String sid : seasonIds) {
            seasonNo++;
            JSONArray arr = bySeason.get(sid);
            for (int i = 0; arr != null && i < arr.length(); i++) {
                JSONObject cardJ = arr.getJSONObject(i);
                String t = cardJ.optString("title", "").trim();
                Matcher em = EP_TITLE.matcher(t);
                int s = seasonNo, e = i + 1; String nm = t;
                if (em.matches()) { s = Integer.parseInt(em.group(1)); e = Integer.parseInt(em.group(2)); nm = em.group(3).trim(); }
                order.add(new int[]{s, e, order.size()}); ids.add(cardJ.getString("_id")); titles.add(nm);
            }
        }
        int n = order.size();
        if (n == 0) throw new Fail("Disney+ has no episodes listed for " + name + ".");
        if (n > 400) throw new Fail("That show has too many episodes to add.");
        Collections.sort(order, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);
        int[] se = new int[n], ep = new int[n], mins = new int[n]; String[] idA = new String[n], nameA = new String[n];
        for (int i = 0; i < n; i++) { int[] o = order.get(i); se[i] = o[0]; ep[i] = o[1]; idA[i] = ids.get(o[2]); nameA[i] = titles.get(o[2]); }
        return store(c, showId, name, "disney", se, ep, idA, nameA, mins, blocks);
    }

    /** Max (hbomax.com) show pages hold season 1's episodes; adding /s2, /s3... to the address gives the other seasons. */
    private static String addMax(Context c, String link, List<String> blocks, Progress p) throws Exception {
        Matcher um = UUID_P.matcher(link.toLowerCase());
        if (!um.find()) throw new Fail("Could not read that Max link. In the app, open the show, tap Share, then Copy link.");
        String showUrl = "https://www.hbomax.com/show/" + um.group();
        JSONObject first = maxPage(showUrl);
        JSONArray seasons = maxSeasons(first);
        if (seasons == null || seasons.length() == 0) throw new Fail("That looks like a movie. Share a link to a TV show.");
        String name = "";
        Matcher nm = Pattern.compile("\"@type\":\\s*\"TVSeries\"[^}]*?\"name\":\\s*\"([^\"]+)\"").matcher(lastHtml);
        if (nm.find()) name = nm.group(1).replace("\\u0026", "&").replace("&amp;", "&").replace("&#x27;", "'").trim();
        if (name.isEmpty()) {
            Matcher tm = Pattern.compile("<title[^>]*>Watch ([^<|]*?)\\s*(\\||-)").matcher(lastHtml);
            if (tm.find()) name = tm.group(1).trim();
        }
        if (name.isEmpty()) throw new Fail("Could not read that show's name.");
        int showId = 1_000_000_000 + Math.abs(showUrl.hashCode() % 1_000_000_000);
        Catalog existing = Catalog.load(c);
        for (Catalog.Show s : existing.shows)
            if (s.id == showId || (s.name.equalsIgnoreCase(name) && s.svc != null && s.svc.name.equals("max"))) throw new Fail(s.name + " is already added.");

        List<int[]> order = new ArrayList<>(); List<String> ids = new ArrayList<>(), titles = new ArrayList<>();
        for (int i = 0; i < seasons.length(); i++) {
            JSONObject se = seasons.getJSONObject(i);
            int sn = se.optInt("seasonNumber", i + 1);
            JSONArray eps = se.optJSONArray("episodes");
            if (eps == null || eps.length() == 0) {
                JSONArray ss = maxSeasons(maxPage(showUrl + "/s" + sn));
                for (int j = 0; ss != null && j < ss.length(); j++)
                    if (ss.getJSONObject(j).optInt("seasonNumber") == sn) eps = ss.getJSONObject(j).optJSONArray("episodes");
            }
            for (int j = 0; eps != null && j < eps.length(); j++) {
                JSONObject e = eps.getJSONObject(j);
                Matcher im = null; String url = e.optString("episodeUrl", "");
                String id = null; Matcher all = UUID_P.matcher(url);
                while (all.find()) id = all.group();
                if (id == null) continue;
                JSONObject t = e.optJSONObject("title");
                order.add(new int[]{sn, e.optInt("episodeNumber", j + 1), order.size()});
                ids.add(id); titles.add(t == null ? "" : t.optString("short", t.optString("full", "")));
            }
            if (p != null) p.at(i + 1, seasons.length());
        }
        int n = order.size();
        if (n == 0) throw new Fail("Max has no episodes listed for " + name + ".");
        if (n > 400) throw new Fail("That show has too many episodes to add.");
        Collections.sort(order, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);
        int[] se = new int[n], ep = new int[n], mins = new int[n]; String[] idA = new String[n], nameA = new String[n];
        for (int i = 0; i < n; i++) { int[] o = order.get(i); se[i] = o[0]; ep[i] = o[1]; idA[i] = ids.get(o[2]); nameA[i] = titles.get(o[2]); }
        return store(c, showId, name, "max", se, ep, idA, nameA, mins, blocks);
    }

    // ---- Netflix -------------------------------------------------------------------------------------------------
    // The public page netflix.com/title/<id> lists each season's first 10 episodes with their real play ids. Longer seasons
    // are completed by counting on from the last id (Netflix numbers a season's episodes in a row, usually): JustWatch says how
    // many episodes the season has, and the last guessed id must still belong to the same show or the guess is dropped.
    private static final String NF_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final Pattern NF_EP = Pattern.compile("\"__typename\":\"Episode\",\"videoId\":(\\d+),\"number\":(\\d+)(?:,\"runtimeSec\":(\\d+))?(?:,\"shortSynopsis\":\"(?:[^\"\\\\]|\\\\.)*+\")?,\"title\":\"((?:[^\"\\\\]|\\\\.)*+)\"");

    private static String nfDecode(String s) {
        Matcher m = Pattern.compile("\\\\(?:x([0-9A-Fa-f]{2})|u([0-9A-Fa-f]{4}))").matcher(s);
        StringBuffer b = new StringBuffer();
        while (m.find()) {
            String h = m.group(1) != null ? m.group(1) : m.group(2);
            m.appendReplacement(b, Matcher.quoteReplacement(String.valueOf((char) Integer.parseInt(h, 16))));
        }
        m.appendTail(b);
        return b.toString().replace("\\\"", "\"").replace("&amp;", "&").trim();
    }

    private static HttpURLConnection nfOpen(String id) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL("https://www.netflix.com/title/" + id).openConnection();
        h.setConnectTimeout(10_000); h.setReadTimeout(25_000);
        h.setRequestProperty("User-Agent", NF_UA); h.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
        return h;
    }

    /** True when this id is a video of the given show (Netflix sends any episode's address to its show's page). */
    private static boolean nfBelongsTo(long id, String showId) {
        try {
            HttpURLConnection h = nfOpen(String.valueOf(id));
            boolean ok = h.getResponseCode() == 200 && h.getURL().getPath().endsWith("/title/" + showId);
            h.disconnect();
            return ok;
        } catch (Exception e) { return false; }
    }

    private static JSONObject jwPost(JSONObject body) throws Exception {
        HttpURLConnection h = (HttpURLConnection) new URL("https://apis.justwatch.com/graphql").openConnection();
        h.setConnectTimeout(10_000); h.setReadTimeout(25_000); h.setDoOutput(true); h.setRequestMethod("POST");
        h.setRequestProperty("User-Agent", "Mozilla/5.0"); h.setRequestProperty("Content-Type", "application/json");
        try (java.io.OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        if (h.getResponseCode() != 200) throw new Fail("JustWatch did not answer.");
        return new JSONObject(read(h.getInputStream()));
    }

    /** Episode titles and per-season counts from JustWatch, for the show whose Netflix page is /title/<showId>. Null when not found.
     *  Two small requests (find the show, then its seasons): one big one is refused as too complex. */
    private static JSONArray nfJustWatch(String name, String showId) {
        try {
            String q1 = "query S($q:String!){popularTitles(country:US,first:8,filter:{searchQuery:$q,objectTypes:[SHOW]}){edges{node{id offers(country:US,platform:WEB){standardWebURL}}}}}";
            JSONArray edges = jwPost(new JSONObject().put("query", q1).put("variables", new JSONObject().put("q", name)))
                    .getJSONObject("data").getJSONObject("popularTitles").getJSONArray("edges");
            String jwId = null;
            for (int i = 0; i < edges.length() && jwId == null; i++) {
                JSONObject n = edges.getJSONObject(i).getJSONObject("node");
                JSONArray offers = n.optJSONArray("offers");
                for (int j = 0; offers != null && j < offers.length(); j++)
                    if (offers.getJSONObject(j).optString("standardWebURL").contains("/title/" + showId)) { jwId = n.getString("id"); break; }
            }
            if (jwId == null) return null;
            String q2 = "query N($id:ID!){node(id:$id){... on Show{seasons{content(country:US,language:en){seasonNumber} "
                    + "episodes(limit:100){content(country:US,language:en){episodeNumber title}}}}}}";
            return jwPost(new JSONObject().put("query", q2).put("variables", new JSONObject().put("id", jwId)))
                    .getJSONObject("data").getJSONObject("node").optJSONArray("seasons");
        } catch (Exception ignored) { return null; }
    }

    private static String addNetflix(Context c, String link, List<String> blocks, Progress p) throws Exception {
        Matcher im = Pattern.compile("(?:/title/|/watch/|jbv=|jbv%3[dD])(\\d{6,10})").matcher(link);
        if (!im.find()) throw new Fail("Could not read that Netflix link. In the app, open the show, tap Share, then Copy link.");
        HttpURLConnection h = nfOpen(im.group(1));
        int code = h.getResponseCode();
        if (code == 404) throw new Fail("Netflix has no show with that link.");
        if (code != 200) throw new Fail("Netflix didn't answer. Try again in a moment.");
        String html = read(h.getInputStream());
        Matcher fm = Pattern.compile("/title/(\\d+)").matcher(h.getURL().getPath());
        if (!fm.find() || fm.group(1).length() > 8) throw new Fail("Could not read that Netflix link.");
        String nid = fm.group(1);
        if (!html.contains("\"@type\":\"TVSeries\"")) throw new Fail("That looks like a movie. Share a link to a TV show.");
        Matcher nm = Pattern.compile("\"@type\":\"TVSeries\"[^}]*?\"name\":\"((?:[^\"\\\\]|\\\\.)*+)\"").matcher(html);
        if (!nm.find()) throw new Fail("Could not read that show's name.");
        String name = nfDecode(nm.group(1));
        int showId = 1_900_000_000 + Integer.parseInt(nid);
        for (Catalog.Show s : Catalog.load(c).shows)
            if (s.id == showId || (s.name.equalsIgnoreCase(name) && s.svc != null && s.svc.name.equals("netflix"))) throw new Fail(s.name + " is already added.");

        List<Integer> starts = new ArrayList<>();
        for (int i = html.indexOf("\"__typename\":\"Season\""); i >= 0; i = html.indexOf("\"__typename\":\"Season\"", i + 10)) starts.add(i);
        if (starts.isEmpty()) throw new Fail("Netflix didn't list any seasons for " + name + ".");
        JSONArray jw = nfJustWatch(name, nid);

        List<int[]> order = new ArrayList<>(); List<String> ids = new ArrayList<>(), titles = new ArrayList<>(); List<Integer> mins = new ArrayList<>();
        int guessed = 0;
        for (int si = 0; si < starts.size(); si++) {
            int from = starts.get(si), to = html.indexOf("\"showMemberType\":\"SEASON\"", from);
            String seg = html.substring(from, to < 0 ? html.length() : to);
            boolean more = seg.contains("\"hasNextPage\":true");
            List<long[]> vis = new ArrayList<>(); List<String> vt = new ArrayList<>();
            Matcher em = NF_EP.matcher(seg);
            while (em.find()) {
                vis.add(new long[]{Long.parseLong(em.group(1)), Integer.parseInt(em.group(2)), em.group(3) == null ? 0 : Math.round(Integer.parseInt(em.group(3)) / 60.0)});
                vt.add(nfDecode(em.group(4)));
            }
            int sn = si + 1;
            for (int k = 0; k < vis.size(); k++) {
                order.add(new int[]{sn, (int) vis.get(k)[1], order.size()});
                ids.add(String.valueOf(vis.get(k)[0])); titles.add(vt.get(k)); mins.add((int) vis.get(k)[2]);
            }
            // a season longer than the page shows: count on from the last id if what is shown ran in a row
            JSONArray jwEps = null;
            for (int j = 0; jw != null && j < jw.length(); j++)
                if (jw.getJSONObject(j).getJSONObject("content").optInt("seasonNumber") == sn) jwEps = jw.getJSONObject(j).optJSONArray("episodes");
            int want = jwEps == null ? 0 : jwEps.length();
            boolean inRow = !vis.isEmpty();
            for (int k = 0; k < vis.size() && inRow; k++) inRow = vis.get(k)[1] == k + 1 && (k == 0 || vis.get(k)[0] == vis.get(k - 1)[0] + 1);
            if (more && inRow && want > vis.size() && want <= 60) {
                long last = vis.get(vis.size() - 1)[0];
                if (nfBelongsTo(last + (want - vis.size()), nid)) {
                    for (int num = vis.size() + 1; num <= want; num++) {
                        String t = "";
                        for (int j = 0; j < jwEps.length(); j++) {
                            JSONObject ec = jwEps.getJSONObject(j).getJSONObject("content");
                            if (ec.optInt("episodeNumber") == num) t = ec.optString("title");
                        }
                        order.add(new int[]{sn, num, order.size()});
                        ids.add(String.valueOf(last + (num - vis.size()))); titles.add(t); mins.add(0); guessed++;
                    }
                }
            }
            if (p != null) p.at(si + 1, starts.size());
        }
        int n = order.size();
        if (n == 0) throw new Fail("Netflix didn't list any episodes for " + name + ".");
        if (n > 400) throw new Fail("That show has too many episodes to add.");
        Collections.sort(order, (a, b) -> a[0] != b[0] ? a[0] - b[0] : a[1] - b[1]);
        int[] se = new int[n], ep = new int[n], mn = new int[n]; String[] idA = new String[n], nameA = new String[n];
        for (int i = 0; i < n; i++) { int[] o = order.get(i); se[i] = o[0]; ep[i] = o[1]; idA[i] = ids.get(o[2]); nameA[i] = titles.get(o[2]); mn[i] = mins.get(o[2]); }
        return store(c, showId, name, "netflix", se, ep, idA, nameA, mn, blocks);
    }

    /** Prime Video shows are played by opening the show and pressing Resume, so only the show's id and name are stored (no episode list).
     *  The name comes after a "#n=" in the link, because Amazon's pages don't give it out. */
    private static String addPrime(Context c, String link, List<String> blocks) throws Exception {
        String name = "";
        int h = link.indexOf("#n=");
        if (h >= 0) { name = java.net.URLDecoder.decode(link.substring(h + 3), "UTF-8").trim(); link = link.substring(0, h); }
        if (name.isEmpty()) throw new Fail("Type the show's name in the name box too. Amazon's links don't include it.");
        if (name.length() > 80) throw new Fail("That name is too long.");
        if (link.contains("//a.co/") || link.contains("amzn.to") || link.contains("amzn.com")) {
            HttpURLConnection hc = (HttpURLConnection) new URL(link).openConnection();
            hc.setConnectTimeout(10_000); hc.setReadTimeout(15_000); hc.setRequestProperty("User-Agent", CHROME);
            hc.getResponseCode(); link = hc.getURL().toString();
        }
        Matcher g = Pattern.compile("amzn1\\.dv\\.gti\\.[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE).matcher(link);
        String id = null;
        if (g.find()) id = g.group().toLowerCase();
        else {
            Matcher a = Pattern.compile("(?:/dp/|/detail/|asin=|/gp/video/detail/)(B[0-9A-Z]{9})").matcher(link);
            if (a.find()) id = a.group(1);
        }
        if (id == null) throw new Fail("Could not read that Prime Video link. In the app, open the show, tap Share, then Copy link, or just type the name.");
        int showId = 1_000_000_000 + Math.abs(id.hashCode() % 1_000_000_000);
        for (Catalog.Show s : Catalog.load(c).shows)
            if (s.id == showId || (s.name.equalsIgnoreCase(name) && s.svc != null && s.svc.name.equals("prime"))) throw new Fail(s.name + " is already added.");
        JSONArray all = stored(c);
        all.put(new JSONObject().put("tvmaze", showId).put("name", name).put("service", "prime").put("runtime", 22)
                .put("mode", "resume").put("show_link", id).put("episodes", new JSONArray()).put("added", System.currentTimeMillis()));
        save(c, all);
        Prefs pf = new Prefs(c);
        for (String b : Blocks.IDS) pf.setEnabled(b, showId, blocks.contains(b));
        return name + "|0";
    }

    private static String lastHtml = "";

    private static JSONObject maxPage(String url) throws Exception {
        String html = getText(url, CHROME);
        lastHtml = html;
        int i = html.indexOf("id=\"__NEXT_DATA__\"");
        if (i < 0) throw new Fail("Max didn't return that show's page.");
        int s = html.indexOf('>', i) + 1, e = html.indexOf("</script>", s);
        return new JSONObject(html.substring(s, e));
    }

    /** The page keeps the season list under props.pageProps.mappedData.<something>.seasons. */
    private static JSONArray maxSeasons(JSONObject d) throws Exception {
        JSONObject md = d.getJSONObject("props").getJSONObject("pageProps").optJSONObject("mappedData");
        if (md == null) return null;
        for (java.util.Iterator<String> it = md.keys(); it.hasNext(); ) {
            JSONObject o = md.optJSONObject(it.next());
            if (o != null && o.optJSONArray("seasons") != null) return o.getJSONArray("seasons");
        }
        return null;
    }

    private static JSONObject disneyPage(String url) throws Exception {
        String html = getText(url, CHROME);
        int i = html.indexOf("id=\"__NEXT_DATA__\"");
        if (i < 0) throw new Fail("Disney+ didn't return that show's page.");
        int s = html.indexOf('>', i) + 1, e = html.indexOf("</script>", s);
        return new JSONObject(html.substring(s, e));
    }

    /** Saves the show and switches it on in the chosen blocks (off in the rest). Returns "name|episode count". */
    private static String store(Context c, int showId, String name, String service, int[] se, int[] ep, String[] ids,
                                String[] names, int[] mins, List<String> blocks) throws Exception {
        int n = ids.length;
        long sum = 0; int cnt = 0;
        for (int v : mins) if (v > 0) { sum += v; cnt++; }
        int avg = cnt == 0 ? 22 : (int) Math.round((double) sum / cnt);
        JSONArray eps = new JSONArray();
        for (int i = 0; i < n; i++) {
            JSONObject e = new JSONObject();
            e.put("s", se[i]); e.put("e", ep[i]);
            e.put("name", names[i] == null || names[i].isEmpty() ? "Episode " + ep[i] : names[i]);
            e.put("runtime", mins[i] > 0 ? mins[i] : avg);
            e.put("link", new JSONObject().put("id", ids[i]).put("source", "added").put("verified", false));
            eps.put(e);
        }
        JSONObject show = new JSONObject().put("tvmaze", showId).put("name", name).put("service", service)
                .put("runtime", avg).put("episodes", eps).put("added", System.currentTimeMillis());
        JSONArray all = stored(c);
        all.put(show);
        save(c, all);
        Prefs pf = new Prefs(c);
        for (String b : Blocks.IDS) pf.setEnabled(b, showId, blocks.contains(b));
        return name + "|" + n;
    }

    /** Tubi's own search: up to six TV series matching the words, as {title, year, link}. */
    static JSONArray searchTubi(String q) throws Exception {
        q = q == null ? "" : q.trim();
        if (q.length() < 2 || q.length() > 80) throw new Fail("Type at least two letters of the show's name.");
        String url = API + "search?search=" + java.net.URLEncoder.encode(q, "UTF-8") + "&" + Q;
        JSONArray all = new JSONArray(getText(url, "Mozilla/5.0"));
        JSONArray out = new JSONArray();
        for (int i = 0; i < all.length() && out.length() < 6; i++) {
            JSONObject o = all.optJSONObject(i);
            if (o == null || !"s".equals(o.optString("type"))) continue;
            out.put(new JSONObject().put("title", o.optString("title")).put("year", o.optInt("year", 0))
                    .put("link", "https://tubitv.com/series/" + o.optString("id")));
        }
        return out;
    }

    private static final String JW_QUERY = "query S($q:String!){popularTitles(country:US,first:12,filter:{searchQuery:$q,objectTypes:[SHOW]})"
            + "{edges{node{... on Show{content(country:US,language:en){title originalReleaseYear} offers(country:US,platform:WEB){monetizationType package{clearName} standardWebURL}}}}}}";

    /** Name search for services with no search of their own. JustWatch knows which service carries each show and links to its page.
     *  This is an unofficial interface of a third party: fine for a family's own use, but not something to rely on in a store release. */
    static JSONArray searchByName(String q, String service) throws Exception {
        q = q == null ? "" : q.trim();
        if (q.length() < 2 || q.length() > 80) throw new Fail("Type at least two letters of the show's name.");
        String key = service.equals("disney") ? "disney" : service.equals("max") ? "max" : service.equals("prime") ? "prime" : service.equals("netflix") ? "netflix" : service.equals("paramount") ? "paramount" : "tubi";
        JSONObject body = new JSONObject().put("query", JW_QUERY).put("variables", new JSONObject().put("q", q));
        HttpURLConnection h = (HttpURLConnection) new URL("https://apis.justwatch.com/graphql").openConnection();
        h.setConnectTimeout(10_000); h.setReadTimeout(20_000); h.setDoOutput(true); h.setRequestMethod("POST");
        h.setRequestProperty("User-Agent", "Mozilla/5.0"); h.setRequestProperty("Content-Type", "application/json");
        try (java.io.OutputStream o = h.getOutputStream()) { o.write(body.toString().getBytes("UTF-8")); }
        if (h.getResponseCode() != 200) throw new Fail("The name search is not available right now. Paste a link instead.");
        JSONArray edges = new JSONObject(read(h.getInputStream())).getJSONObject("data").getJSONObject("popularTitles").getJSONArray("edges");
        JSONArray out = new JSONArray();
        for (int i = 0; i < edges.length() && out.length() < 6; i++) {
            JSONObject n = edges.getJSONObject(i).getJSONObject("node");
            JSONArray offers = n.optJSONArray("offers");
            JSONObject c = n.optJSONObject("content");
            if (offers == null || c == null) continue;
            String link = null;
            for (int j = 0; j < offers.length() && link == null; j++) {
                JSONObject o = offers.getJSONObject(j);
                String pk = o.getJSONObject("package").optString("clearName").toLowerCase();
                if ("FLATRATE".equals(o.optString("monetizationType")) && pk.contains(key) && (!key.equals("max") || !pk.contains("amazon")))
                    link = o.optString("standardWebURL", null);
            }
            if (link != null) out.put(new JSONObject().put("title", c.optString("title")).put("year", c.optInt("originalReleaseYear", 0)).put("link", link));
        }
        return out;
    }

    static String serviceName(String s) { return s.equals("tubi") ? "Tubi" : s.equals("paramount") ? "Paramount+" : s.equals("disney") ? "Disney+" : s.equals("max") ? "Max" : s.equals("prime") ? "Prime Video" : s.equals("netflix") ? "Netflix" : s; }

    /** "S01:E04 - Enter...the Viper" -> "Enter...the Viper". */
    static String cleanTitle(String t) {
        if (t == null) return null;
        return t.replaceFirst("^S\\d+:E\\d+\\s*-\\s*", "").trim();
    }

    private static JSONObject get(String url) throws Exception { return new JSONObject(getText(url, "Mozilla/5.0")); }

    private static String getText(String url, String agent) throws Exception {
        for (int attempt = 0; ; attempt++) {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(10_000); h.setReadTimeout(25_000);
                h.setRequestProperty("User-Agent", agent);
                if (h.getResponseCode() == 404) throw new Fail("Could not find that show. Check the link and try again.");
                if (h.getResponseCode() != 200) throw new java.io.IOException("HTTP " + h.getResponseCode());
                return read(h.getInputStream());
            } catch (Fail f) { throw f;
            } catch (Exception e) {
                if (attempt >= 2) throw new Fail("Could not reach the streaming service. Check the TV's internet and try again.");
            }
        }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        in.close();
        return out.toString("UTF-8");
    }
}
