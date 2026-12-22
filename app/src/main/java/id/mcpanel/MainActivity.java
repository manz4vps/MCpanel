package id.mcpanel;
import android.app.Activity; import android.content.*; import android.net.Uri; import android.os.*;
import android.webkit.*; import android.widget.Toast;
import java.io.*; import java.net.*; import java.nio.file.Files; import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
  static final String MOJANG = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
    PAPER = "https://fill.papermc.io/v3/projects/paper", PURPUR = "https://api.purpurmc.org/v2/purpur";
  static volatile boolean busy;
  long lastTicks, lastAt; int cpu;
  WebView web; SharedPreferences sp; File root, server, upDir, exportFile;

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    sp = getSharedPreferences("p", 0); root = new File(getFilesDir(), "servers");
    select(sp.getString("server", "default"));
    web = new WebView(this); web.setBackgroundColor(0xff0f172a); web.setFitsSystemWindows(true);
    web.getSettings().setJavaScriptEnabled(true);
    web.setWebChromeClient(new WebChromeClient());
    web.addJavascriptInterface(this, "N");
    web.loadUrl("file:///android_asset/index.html");
    setContentView(web);
    checkUpdate(false);
  }
  void checkUpdate(boolean manual) {
    new Thread(() -> { try {
      JSONObject rel = new JSONObject(Java.get("https://api.github.com/repos/" + getString(R.string.repo) + "/releases/latest"));
      int latest = Integer.parseInt(rel.getString("tag_name").substring(1));
      if (latest <= getPackageManager().getPackageInfo(getPackageName(), 0).versionCode) { if (manual) toast("App sudah versi terbaru"); return; }
      String url = rel.getJSONArray("assets").getJSONObject(0).getString("browser_download_url");
      runOnUiThread(() -> { if (!isFinishing()) new android.app.AlertDialog.Builder(this).setTitle("Update tersedia")
        .setMessage("Versi 2." + latest + " sudah rilis. Update sekarang?").setNegativeButton("Nanti", null)
        .setPositiveButton("Update", (d, w) -> update(url)).show(); });
    } catch (Exception e) { Srv.add("Cek update gagal: " + e); if (manual) toast("Cek update gagal: " + e); } }).start();
  }
  void update(String url) {
    if (Srv.running()) { toast("Stop server dulu, lalu buka ulang app"); return; }
    toast("Mengunduh update...");
    bg(() -> {
      File apk = new File(getCacheDir(), "update.apk"); Java.download(url, apk);
      android.content.pm.PackageInstaller pi = getPackageManager().getPackageInstaller();
      int id = pi.createSession(new android.content.pm.PackageInstaller.SessionParams(android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL));
      try (android.content.pm.PackageInstaller.Session s = pi.openSession(id)) {
        try (InputStream in = new FileInputStream(apk); OutputStream out = s.openWrite("apk", 0, apk.length())) {
          byte[] buf = new byte[65536]; for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
          s.fsync(out);
        }
        int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? android.app.PendingIntent.FLAG_MUTABLE : 0);
        s.commit(android.app.PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), flags).getIntentSender());
      }
    });
  }
  protected void onNewIntent(Intent i) {
    super.onNewIntent(i);
    int st = i.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -999);
    if (st == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) startActivity((Intent) i.getParcelableExtra(Intent.EXTRA_INTENT));
    else if (st > 0) toast("Update gagal: " + i.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE));
  }
  void select(String n) { server = new File(root, n); server.mkdirs(); sp.edit().putString("server", n).apply(); }
  void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }
  interface Job { void run() throws Exception; }
  void bg(Job j) {
    if (busy) { toast("Tunggu proses sebelumnya selesai"); return; }
    busy = true;
    new Thread(() -> { try { j.run(); toast("Selesai"); } catch (Exception e) { Srv.add(e.toString()); toast(e.toString()); } finally { busy = false; runOnUiThread(() -> web.evaluateJavascript("window.done&&done()", null)); } }).start();
  }
  File file(String rel) throws IOException {
    File f = new File(server, rel);
    if (!(f.getCanonicalPath() + "/").startsWith(server.getCanonicalPath() + "/")) throw new IOException("Path ditolak");
    return f;
  }

  @JavascriptInterface public String call(String a, String x, String y) {
    try {
      JSONObject r = new JSONObject();
      switch (a) {
        case "state": {
          r.put("server", server.getName()).put("on", Srv.running()).put("log", Srv.text()).put("up", Srv.running() ? (System.currentTimeMillis() - Srv.since) / 1000 : 0);
          r.put("rx", android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())).put("tx", android.net.TrafficStats.getUidTxBytes(android.os.Process.myUid())); r.put("sw", sp.getString("sw_" + server.getName(), "")); r.put("mc", sp.getString("mc_" + server.getName(), "")); r.put("java", sp.getInt("java", 21)).put("ram", sp.getInt("ram", 1024)).put("args", sp.getString("args", "")).put("disk", getFilesDir().getUsableSpace() >> 20);
          int used = 0;
          if (Srv.running()) try {
            java.lang.reflect.Field p = Srv.proc.getClass().getDeclaredField("pid"); p.setAccessible(true);
            for (String l : Files.readAllLines(new File("/proc/" + p.getInt(Srv.proc) + "/status").toPath())) if (l.startsWith("VmRSS")) used = Integer.parseInt(l.replaceAll("\\D", "")) / 1024;
            String st = new String(Files.readAllBytes(new File("/proc/" + p.getInt(Srv.proc) + "/stat").toPath()));
            String[] v = st.substring(st.lastIndexOf(')') + 2).split(" ");
            long ticks = Long.parseLong(v[11]) + Long.parseLong(v[12]), now = SystemClock.elapsedRealtime();
            if (now - lastAt > 1000) { cpu = lastAt == 0 ? 0 : (int) Math.max(0, (ticks - lastTicks) * 1000 / (now - lastAt) / Runtime.getRuntime().availableProcessors()); lastTicks = ticks; lastAt = now; }
          } catch (Exception ignored) {}
          String ip = "127.0.0.1";
          for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
            for (InetAddress i : Collections.list(n.getInetAddresses())) if (i instanceof Inet4Address && !i.isLoopbackAddress() && n.getName().startsWith("wlan")) ip = i.getHostAddress();
          return r.put("cpu", Srv.running() ? cpu : 0).put("used", used).put("ip", ip).put("port", props().getProperty("server-port", "25565")).toString();
        }
        case "http": new Thread(() -> { String t = ""; try { t = Java.get(y); } catch (Exception e) { toast("Gagal: " + e); } String q = JSONObject.quote(t); runOnUiThread(() -> web.evaluateJavascript("got(" + x + "," + q + ")", null)); }).start(); break;
        case "dl": { if (!x.startsWith("https://")) { toast("Harus link https"); break; } File to = file(y); to.getParentFile().mkdirs(); bg(() -> Java.download(x, to)); break; }
        case "mkdir": if (!file(x).mkdirs()) toast("Gagal / sudah ada"); break;
        case "zip": { JSONArray n = new JSONArray(x); File to = file(y);
          bg(() -> { try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new FileOutputStream(to))) { for (int i = 0; i < n.length(); i++) add(z, file(n.getString(i)), "", to); } }); break; }
        case "export": exportFile = file(x); startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").putExtra(Intent.EXTRA_TITLE, exportFile.getName()), 2); break;
        case "clear": synchronized (Srv.class) { Srv.log.setLength(0); } break;
        case "java": { int v = Integer.parseInt(x); if (Srv.running()) { toast("Stop server dulu"); break; }
          sp.edit().putInt("java", v).apply(); if (!new File(getFilesDir(), "java" + v + ".ok").exists()) bg(() -> Java.install(getFilesDir(), v)); break; }
        case "update": toast("Mengecek update..."); checkUpdate(true); break;
        case "cmd": Srv.send(x); break;
        case "kill": if (Srv.running()) Srv.proc.destroy(); break;
        case "start": return start();
        case "eula": Files.write(file("eula.txt").toPath(), "eula=true\n".getBytes()); return start();
        case "servers": { JSONArray l = new JSONArray(); for (File f : root.listFiles()) l.put(f.getName()); return l.toString(); }
        case "select": if (Srv.running()) toast("Stop server dulu"); else if (x.matches("[\\w-]+")) select(x); else toast("Pakai huruf/angka saja"); break;
        case "list": {
          JSONArray l = new JSONArray(); File[] fs = file(x).listFiles();
          if (fs != null) { Arrays.sort(fs); for (File f : fs) l.put(new JSONObject().put("n", f.getName()).put("d", f.isDirectory()).put("s", f.length())); }
          return l.toString();
        }
        case "read": { File f = file(x); if (f.length() > 200000) { toast("File terlalu besar"); return ""; } return r.put("t", new String(Files.readAllBytes(f.toPath()))).toString(); }
        case "save": Files.write(file(x).toPath(), y.getBytes()); break;
        case "del": if (!file(x).equals(file(""))) wipe(file(x)); break;
        case "rename": if (!file(x).renameTo(file(y))) toast("Gagal rename"); break;
        case "upload": upDir = file(x); upDir.mkdirs(); startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1); break;
        case "unzip": if (Srv.running()) toast("Stop server dulu"); else unzip(file(x)); break;
        case "set": if (x.equals("args")) sp.edit().putString(x, y).apply(); else sp.edit().putInt(x, Integer.parseInt(y)).apply(); break;
        case "prop": { Properties p = props(); p.setProperty(x, y); try (OutputStream o = new FileOutputStream(file("server.properties"))) { p.store(o, null); } break; }
        case "props": return new JSONObject((Map) props()).toString();
        case "versions": new Thread(() -> versions(Integer.parseInt(x))).start(); break;
        case "install": if (Srv.running()) toast("Stop server dulu"); else install(Integer.parseInt(x), y); break;
        case "plugin": { if (!x.startsWith("https://") || !new URL(x).getPath().endsWith(".jar")) { toast("Harus link https .jar"); break; }
          File to = file("plugins/" + new File(new URL(x).getPath()).getName()); to.getParentFile().mkdirs(); bg(() -> Java.download(x, to)); break; }
      }
    } catch (Exception e) { toast(e.toString()); }
    return "";
  }
  void add(java.util.zip.ZipOutputStream z, File f, String base, File skip) throws IOException {
    if (f.equals(skip)) return;
    if (f.isDirectory()) { for (File c : f.listFiles()) add(z, c, base + f.getName() + "/", skip); return; }
    z.putNextEntry(new java.util.zip.ZipEntry(base + f.getName()));
    Files.copy(f.toPath(), z); z.closeEntry();
  }
  void wipe(File f) {
    if (f.isDirectory() && !Files.isSymbolicLink(f.toPath())) for (File c : f.listFiles()) wipe(c);
    if (!f.delete()) toast("Gagal hapus " + f.getName());
  }
  Properties props() throws IOException {
    Properties p = new Properties(); File f = file("server.properties");
    if (f.exists()) try (InputStream in = new FileInputStream(f)) { p.load(in); }
    return p;
  }
  String start() throws IOException {
    if (Srv.running()) return "";
    File home = Java.home(getFilesDir(), sp.getInt("java", 21)), eula = file("eula.txt");
    if (!new File(home, "bin/java").exists() || !file("server.jar").exists()) { toast("Install server dulu di menu Startup"); return ""; }
    if (!eula.exists() || !new String(Files.readAllBytes(eula.toPath())).contains("eula=true")) return "eula";
    startForegroundService(new Intent(this, Srv.class).putExtra("dir", server.getPath()).putExtra("java", home.getPath()).putExtra("jar", "server.jar")
      .putExtra("ram", sp.getInt("ram", 1024)).putExtra("args", sp.getString("args", "")));
    return "";
  }
  void unzip(File zip) {
    File dir = zip.getParentFile();
    bg(() -> { try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
      String base = dir.getCanonicalPath() + File.separator;
      for (java.util.zip.ZipEntry e : Collections.list(z.entries())) {
        File out = new File(dir, e.getName());
        if (!out.getCanonicalPath().startsWith(base)) continue;
        if (e.isDirectory()) { out.mkdirs(); continue; }
        out.getParentFile().mkdirs();
        try (InputStream in = z.getInputStream(e)) { Java.copy(in, out); }
      }
    } });
  }
  protected void onActivityResult(int q, int code, Intent i) {
    if (code != RESULT_OK || i == null) return;
    if (q == 2) { Uri to = i.getData(); File from = exportFile; if (from != null) bg(() -> { try (OutputStream o = getContentResolver().openOutputStream(to)) { Files.copy(from.toPath(), o); } }); return; }
    if (upDir == null) return;
    Uri u = i.getData(); File dir = upDir;
    try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) {
      c.moveToFirst(); String n = new File(c.getString(c.getColumnIndexOrThrow("_display_name"))).getName();
      bg(() -> { try (InputStream in = getContentResolver().openInputStream(u)) { Java.copy(in, new File(dir, n)); } });
    }
  }
  void versions(int type) {
    try {
      JSONArray out = new JSONArray();
      if (type == 0) {
        JSONObject g = new JSONObject(Java.get(PAPER)).getJSONObject("versions");
        for (Iterator<String> k = g.keys(); k.hasNext(); ) { JSONArray v = g.getJSONArray(k.next()); for (int i = 0; i < v.length(); i++) if (!v.getString(i).contains("-")) out.put(v.getString(i)); }
      } else if (type == 1) {
        JSONArray v = new JSONObject(Java.get(PURPUR)).getJSONArray("versions");
        for (int i = v.length() - 1; i >= 0; i--) out.put(v.getString(i));
      } else {
        JSONArray v = new JSONObject(Java.get(MOJANG)).getJSONArray("versions");
        for (int i = 0; i < v.length(); i++) if (v.getJSONObject(i).getString("type").equals("release")) out.put(v.getJSONObject(i).getString("id"));
      }
      runOnUiThread(() -> web.evaluateJavascript("versions(" + out + ")", null));
    } catch (Exception e) { toast("Gagal: " + e); }
  }
  void install(int type, String ver) {
    File dir = server, files = getFilesDir();
    bg(() -> {
      Srv.add("Cek versi " + ver + "...");
      String url = null; int java = 21;
      JSONArray all = new JSONObject(Java.get(MOJANG)).getJSONArray("versions");
      for (int i = 0; i < all.length(); i++) {
        JSONObject o = all.getJSONObject(i);
        if (!o.getString("id").equals(ver)) continue;
        JSONObject info = new JSONObject(Java.get(o.getString("url"))), jv = info.optJSONObject("javaVersion");
        int need = jv == null ? 17 : jv.getInt("majorVersion");
        java = need <= 17 ? 17 : need <= 21 ? 21 : 25;
        if (type == 2) url = info.getJSONObject("downloads").getJSONObject("server").getString("url");
      }
      if (type == 0) {
        JSONArray l = new JSONArray(Java.get(PAPER + "/versions/" + ver + "/builds"));
        JSONObject pick = l.getJSONObject(0);
        for (int i = 0; i < l.length(); i++) if (l.getJSONObject(i).getString("channel").equals("STABLE")) { pick = l.getJSONObject(i); break; }
        url = pick.getJSONObject("downloads").getJSONObject("server:default").getString("url");
      } else if (type == 1) url = PURPUR + "/" + ver + "/latest/download";
      if (url == null) throw new IOException("Server jar tidak tersedia");
      if (!new File(files, "java" + java + ".ok").exists()) Java.install(files, java);
      Srv.add("Download server.jar...");
      Java.download(url, new File(dir, "server.jar"));
      sp.edit().putInt("java", java).putString("mc_" + dir.getName(), ver).putString("sw_" + dir.getName(), new String[]{"Paper", "Purpur", "Vanilla"}[type] + " " + ver).apply();
      Srv.add("Siap! Tekan Start");
    });
  }
}
