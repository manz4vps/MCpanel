package id.mcpanel;
import android.app.*; import android.content.*; import android.net.Uri; import android.os.*;
import android.view.View; import android.widget.*;
import java.io.*; import java.net.*; import java.nio.file.Files; import java.util.*;
import org.json.*;

public class MainActivity extends Activity {
  LinearLayout body; SharedPreferences sp; File root, server, cwd; TextView console;
  final Handler h = new Handler(Looper.getMainLooper());
  interface Job { void run() throws Exception; }
  interface In { void ok(String s) throws Exception; }

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    sp = getSharedPreferences("p", 0); root = new File(getFilesDir(), "servers"); root.mkdirs();
    select(sp.getString("server", "default"));
    LinearLayout all = col(), tabs = new LinearLayout(this);
    all.setFitsSystemWindows(true); body = col();
    String[] names = {"Home", "Terminal", "File", "Startup", "Network", "Plugin"};
    Runnable[] pages = {this::home, this::terminal, () -> files(cwd), this::startup, this::network, this::plugins};
    for (int i = 0; i < names.length; i++) { Runnable r = pages[i]; btn(tabs, names[i], () -> open(r)); }
    HorizontalScrollView hs = new HorizontalScrollView(this); hs.addView(tabs); all.addView(hs);
    ScrollView sv = new ScrollView(this); sv.addView(body); all.addView(sv);
    setContentView(all); open(this::home);
    h.post(new Runnable() { public void run() { if (console != null) console.setText(Srv.text()); h.postDelayed(this, 1000); } });
  }
  boolean inFiles;
  void open(Runnable r) { inFiles = false; console = null; body.removeAllViews(); r.run(); }
  void select(String n) { server = new File(root, n); server.mkdirs(); cwd = server; sp.edit().putString("server", n).apply(); }
  LinearLayout col() { LinearLayout l = new LinearLayout(this); l.setOrientation(LinearLayout.VERTICAL); return l; }
  TextView text(String s) { TextView t = new TextView(this); t.setText(s); t.setPadding(24, 16, 24, 16); body.addView(t); return t; }
  Button btn(LinearLayout p, String s, Runnable r) { Button x = new Button(this); x.setText(s); x.setAllCaps(false); x.setOnClickListener(v -> r.run()); p.addView(x); return x; }
  void toast(String s) { runOnUiThread(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }
  void bg(Job j) { new Thread(() -> { try { j.run(); toast("Selesai"); } catch (Exception e) { Srv.add(e.toString()); toast(e.toString()); } }).start(); }
  void safe(Job j) { try { j.run(); } catch (Exception e) { toast(e.toString()); } }
  void ask(String title, String val, In in) {
    EditText e = new EditText(this); e.setText(val);
    new AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("OK", (d, w) -> safe(() -> in.ok(e.getText().toString().trim()))).setNegativeButton("Batal", null).show();
  }
  String read(File f) throws IOException { return f.exists() ? new String(Files.readAllBytes(f.toPath())) : ""; }
  void write(File f, String s) throws IOException { Files.write(f.toPath(), s.getBytes()); }

  void home() {
    text("Server aktif: " + server.getName() + (Srv.running() ? "\nStatus: ONLINE" : "\nStatus: OFFLINE"));
    btn(body, "▶ Start", this::start);
    btn(body, "■ Stop", () -> Srv.send("stop"));
    btn(body, "+ Server baru", () -> ask("Nama server", "", s -> { if (s.matches("[\\w-]+")) { select(s); open(this::home); } else toast("Pakai huruf/angka saja"); }));
    text("Daftar server:");
    for (File f : root.listFiles()) btn(body, f.getName(), () -> { select(f.getName()); open(this::home); });
  }
  void start() {
    if (Srv.running()) { toast("Matikan dulu server yang jalan"); return; }
    File java = Java.home(getFilesDir(), sp.getInt("java", 21)), jar = new File(server, sp.getString("jar", "server.jar"));
    if (!new File(java, "bin/java").exists()) { toast("Pasang Java dulu di tab Startup"); return; }
    if (!jar.exists()) { toast("server jar belum ada, upload di tab File"); return; }
    File eula = new File(server, "eula.txt");
    safe(() -> {
      if (!read(eula).contains("eula=true")) {
        new AlertDialog.Builder(this).setMessage("Setuju Minecraft EULA? (aka.ms/MinecraftEULA)").setPositiveButton("Setuju", (d, w) -> safe(() -> { write(eula, "eula=true\n"); start(); })).setNegativeButton("Tidak", null).show();
        return;
      }
      startForegroundService(new Intent(this, Srv.class).putExtra("dir", server.getPath()).putExtra("java", java.getPath()).putExtra("jar", jar.getName())
        .putExtra("ram", sp.getInt("ram", 1024)).putExtra("args", sp.getString("args", "")));
      open(this::terminal);
    });
  }
  void terminal() {
    EditText in = new EditText(this); in.setHint("command, misal: op Nama"); in.setSingleLine(); body.addView(in);
    btn(body, "Kirim", () -> { Srv.send(in.getText().toString()); in.setText(""); });
    console = text(Srv.text()); console.setTypeface(android.graphics.Typeface.MONOSPACE); console.setTextSize(11);
  }
  void files(File d) {
    cwd = d; inFiles = true; open2(); text("/" + root.toURI().relativize(d.toURI()).getPath());
    if (!d.equals(server)) btn(body, "⬆ Kembali", () -> files(d.getParentFile()));
    btn(body, "Upload file ke sini", this::pick);
    for (File f : d.listFiles()) {
      Button x = btn(body, (f.isDirectory() ? "📁 " : "📄 ") + f.getName(), () -> {
        if (f.isDirectory()) files(f);
        else if (f.getName().toLowerCase().endsWith(".zip")) new AlertDialog.Builder(this).setMessage("Ekstrak " + f.getName() + " di folder ini? File bernama sama akan ditimpa.")
          .setPositiveButton("Ekstrak", (a, w) -> unzip(f, d)).setNegativeButton("Batal", null).show();
        else if (f.length() < 100000 && f.getName().matches(".*\\.(txt|yml|yaml|json|properties|log|conf|toml)")) safe(() -> ask(f.getName(), read(f), s -> write(f, s)));
      });
      x.setOnLongClickListener(v -> { new AlertDialog.Builder(this).setMessage("Hapus " + f.getName() + "?").setPositiveButton("Hapus", (a, w) -> { if (!f.delete()) toast("Folder harus kosong"); files(d); }).setNegativeButton("Batal", null).show(); return true; });
    }
  }
  void unzip(File zip, File dir) {
    if (busy || Srv.running()) { toast("Stop server / tunggu proses selesai dulu"); return; }
    busy = true; toast("Mengekstrak...");
    bg(() -> { try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
      String base = dir.getCanonicalPath() + File.separator;
      for (java.util.zip.ZipEntry e : Collections.list(z.entries())) {
        File out = new File(dir, e.getName());
        if (!out.getCanonicalPath().startsWith(base)) continue;
        if (e.isDirectory()) { out.mkdirs(); continue; }
        out.getParentFile().mkdirs();
        try (InputStream in = z.getInputStream(e)) { Java.copy(in, out); }
      }
      runOnUiThread(() -> { if (inFiles && cwd.equals(dir)) files(dir); });
    } finally { busy = false; } });
  }
  void open2() { body.removeAllViews(); }
  void pick() { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1); }
  protected void onActivityResult(int q, int r, Intent i) {
    if (r != RESULT_OK || i == null) return;
    Uri u = i.getData(); File dir = cwd;
    try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) {
      c.moveToFirst(); String n = new File(c.getString(c.getColumnIndexOrThrow("_display_name"))).getName();
      bg(() -> { try (InputStream in = getContentResolver().openInputStream(u)) { Java.copy(in, new File(dir, n)); } });
    }
  }
  static boolean busy;
  static final String MOJANG = "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json",
    PAPER = "https://fill.papermc.io/v3/projects/paper", PURPUR = "https://api.purpurmc.org/v2/purpur";
  void chooseType() {
    String[] t = {"Paper (support plugin)", "Purpur (support plugin)", "Vanilla"};
    new AlertDialog.Builder(this).setTitle("Jenis server").setItems(t, (d, i) -> loadVersions(i)).show();
  }
  void loadVersions(int type) {
    toast("Ambil daftar versi...");
    new Thread(() -> { try {
      List<String> list = new ArrayList<>();
      if (type == 0) {
        JSONObject g = new JSONObject(Java.get(PAPER)).getJSONObject("versions");
        for (Iterator<String> k = g.keys(); k.hasNext(); ) { JSONArray a = g.getJSONArray(k.next()); for (int i = 0; i < a.length(); i++) if (!a.getString(i).contains("-")) list.add(a.getString(i)); }
      } else if (type == 1) {
        JSONArray a = new JSONObject(Java.get(PURPUR)).getJSONArray("versions");
        for (int i = a.length() - 1; i >= 0; i--) list.add(a.getString(i));
      } else {
        JSONArray a = new JSONObject(Java.get(MOJANG)).getJSONArray("versions");
        for (int i = 0; i < a.length(); i++) if (a.getJSONObject(i).getString("type").equals("release")) list.add(a.getJSONObject(i).getString("id"));
      }
      String[] v = list.toArray(new String[0]);
      runOnUiThread(() -> { if (!isFinishing()) new AlertDialog.Builder(this).setTitle("Pilih versi").setItems(v, (d, i) -> installServer(type, v[i])).show(); });
    } catch (Exception e) { toast("Gagal: " + e); } }).start();
  }
  void installServer(int type, String ver) {
    if (busy || Srv.running()) { toast("Tunggu install selesai / stop server dulu"); return; }
    busy = true; File dir = server, files = getFilesDir(); open(this::terminal);
    bg(() -> { try {
      Srv.add("Cek versi " + ver + "...");
      String url = null; int java = 21;
      JSONArray all = new JSONObject(Java.get(MOJANG)).getJSONArray("versions");
      for (int i = 0; i < all.length(); i++) {
        JSONObject o = all.getJSONObject(i);
        if (!o.getString("id").equals(ver)) continue;
        JSONObject info = new JSONObject(Java.get(o.getString("url")));
        JSONObject jv = info.optJSONObject("javaVersion");
        int need = jv == null ? 17 : jv.getInt("majorVersion");
        java = need <= 17 ? 17 : need <= 21 ? 21 : 25;
        if (type == 2) url = info.getJSONObject("downloads").getJSONObject("server").getString("url");
      }
      if (type == 0) {
        JSONArray b = new JSONArray(Java.get(PAPER + "/versions/" + ver + "/builds"));
        JSONObject pick = b.getJSONObject(0);
        for (int i = 0; i < b.length(); i++) if (b.getJSONObject(i).getString("channel").equals("STABLE")) { pick = b.getJSONObject(i); break; }
        url = pick.getJSONObject("downloads").getJSONObject("server:default").getString("url");
      } else if (type == 1) url = PURPUR + "/" + ver + "/latest/download";
      if (url == null) throw new IOException("Server jar tidak tersedia");
      if (!new File(files, "java" + java + ".ok").exists()) Java.install(files, java);
      Srv.add("Download server.jar...");
      Java.download(url, new File(dir, "server.jar"));
      sp.edit().putInt("java", java).putString("jar", "server.jar").apply();
      Srv.add("Siap! Tekan Start di Home");
    } finally { busy = false; } });
  }
  void startup() {
    btn(body, "⬇ Install server (pilih versi)", this::chooseType);
    text("Java terpilih: " + sp.getInt("java", 21) + "  |  RAM: " + sp.getInt("ram", 1024) + " MB\nJar: " + sp.getString("jar", "server.jar"));
    for (int v : new int[]{17, 21, 25}) {
      boolean ok = new File(getFilesDir(), "java" + v + ".ok").exists();
      btn(body, (ok ? "Pakai Java " : "Install Java ") + v, () -> {
        sp.edit().putInt("java", v).apply();
        if (ok) open(this::startup); else { open(this::terminal); bg(() -> Java.install(getFilesDir(), v)); }
      });
    }
    btn(body, "Ubah RAM (MB)", () -> ask("RAM MB (HP 32-bit maks ±1024)", "" + sp.getInt("ram", 1024), s -> { sp.edit().putInt("ram", Integer.parseInt(s)).apply(); open(this::startup); }));
    btn(body, "Nama jar", () -> ask("Nama jar", sp.getString("jar", "server.jar"), s -> { sp.edit().putString("jar", s).apply(); open(this::startup); }));
    btn(body, "Argumen JVM", () -> ask("Argumen JVM", sp.getString("args", ""), s -> sp.edit().putString("args", s).apply()));
  }
  void network() {
    StringBuilder s = new StringBuilder("IP lokal:\n");
    safe(() -> { for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
      for (InetAddress a : Collections.list(n.getInetAddresses())) if (a instanceof Inet4Address && !a.isLoopbackAddress()) s.append(n.getName()).append(": ").append(a.getHostAddress()).append('\n'); });
    text(s.toString());
    for (String k : new String[]{"server-port", "max-players", "motd", "online-mode"}) btn(body, "Ubah " + k, () -> safe(() -> {
      File f = new File(server, "server.properties"); Properties p = new Properties();
      if (f.exists()) try (InputStream in = new FileInputStream(f)) { p.load(in); }
      ask(k, p.getProperty(k, ""), v -> { p.setProperty(k, v); try (OutputStream o = new FileOutputStream(f)) { p.store(o, null); } });
    }));
  }
  void plugins() {
    File d = new File(server, "plugins"); d.mkdirs();
    text("Butuh server Paper/Spigot/Purpur. Tap = aktif/nonaktif, tahan = hapus. Restart server setelah ubah.");
    btn(body, "+ Download dari URL", () -> ask("Link langsung .jar", "https://", s -> {
      String n = new File(new URL(s).getPath()).getName();
      if (!n.endsWith(".jar")) { toast("Link harus berakhiran .jar"); return; }
      bg(() -> { Java.download(s, new File(d, n)); runOnUiThread(() -> open(this::plugins)); });
    }));
    btn(body, "+ Upload dari HP", () -> { cwd = d; pick(); });
    for (File f : d.listFiles(x -> x.isFile())) {
      Button x = btn(body, (f.getName().endsWith(".jar") ? "✅ " : "⛔ ") + f.getName(), () -> {
        String p = f.getPath(); f.renameTo(new File(p.endsWith(".off") ? p.substring(0, p.length() - 4) : p + ".off")); open(this::plugins);
      });
      x.setOnLongClickListener(v -> { new AlertDialog.Builder(this).setMessage("Hapus " + f.getName() + "?").setPositiveButton("Hapus", (a, w) -> { f.delete(); open(this::plugins); }).setNegativeButton("Batal", null).show(); return true; });
    }
  }
}
