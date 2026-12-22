package id.mcpanel;
import android.os.Build; import android.system.Os;
import java.io.*; import java.net.URL; import java.util.*;
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream;
import org.apache.commons.compress.archivers.tar.*;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;

// Ambil OpenJDK + dependensinya dari repo Termux, ekstrak ke files/usr
class Java {
  static final String REPO = "https://packages.termux.dev/apt/termux-main/", PREFIX = "/data/data/com.termux/files/usr";
  static File home(File files, int v) { return new File(files, "usr/lib/jvm/java-" + v + "-openjdk"); }
  static InputStream net(String url) throws IOException {
    java.net.URLConnection c = new URL(url).openConnection();
    c.setRequestProperty("User-Agent", "MCPanel/1.1 (personal Android server panel)");
    c.setConnectTimeout(20000); c.setReadTimeout(60000);
    return c.getInputStream();
  }
  static String get(String url) throws IOException {
    try (Scanner s = new Scanner(net(url), "UTF-8").useDelimiter("\\A")) { return s.next(); }
  }
  static void download(String url, File to) throws IOException {
    File tmp = new File(to.getPath() + ".part");
    try (InputStream in = net(url)) { copy(in, tmp); }
    if (!tmp.renameTo(to)) throw new IOException("Gagal simpan " + to.getName());
  }
  static void copy(InputStream in, File to) throws IOException {
    try (OutputStream o = new FileOutputStream(to)) { byte[] b = new byte[65536]; for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n); }
  }
  static void install(File files, int v) throws Exception {
    String arch = Build.SUPPORTED_ABIS[0].startsWith("arm64") ? "aarch64" : Build.SUPPORTED_ABIS[0].startsWith("arm") ? "arm" : "x86_64";
    Map<String, Map<String, String>> index = new HashMap<>();
    Map<String, String> p = new HashMap<>();
    try (BufferedReader r = new BufferedReader(new InputStreamReader(new URL(REPO + "dists/stable/main/binary-" + arch + "/Packages").openStream()))) {
      for (String s; (s = r.readLine()) != null; ) {
        if (s.isEmpty()) { index.put(p.get("Package"), p); p = new HashMap<>(); }
        else if (!s.startsWith(" ") && s.contains(": ")) { String[] kv = s.split(": ", 2); p.put(kv[0], kv[1]); }
      }
    }
    if (!index.containsKey("openjdk-" + v)) throw new IOException("Java " + v + " tidak ada untuk " + arch);
    Deque<String> q = new ArrayDeque<>(); q.add("openjdk-" + v); Set<String> done = new HashSet<>();
    File usr = new File(files, "usr");
    while (!q.isEmpty()) {
      String name = q.poll(); Map<String, String> m = index.get(name);
      if (m == null || !done.add(name)) continue;
      for (String d : m.getOrDefault("Depends", "").split(",")) q.add(d.trim().split("[ (|]")[0]);
      Srv.add("Pasang " + name);
      File deb = new File(files, "tmp.deb"); download(REPO + m.get("Filename"), deb);
      extract(deb, usr); deb.delete();
    }
    new File(files, "java" + v + ".ok").createNewFile();
    Srv.add("Java " + v + " selesai dipasang");
  }
  static void extract(File deb, File usr) throws Exception {
    try (ArArchiveInputStream ar = new ArArchiveInputStream(new FileInputStream(deb))) {
      for (org.apache.commons.compress.archivers.ArchiveEntry a; (a = ar.getNextEntry()) != null; ) {
        if (!a.getName().startsWith("data.tar.xz")) continue;
        TarArchiveInputStream tar = new TarArchiveInputStream(new XZCompressorInputStream(ar));
        for (TarArchiveEntry e; (e = tar.getNextTarEntry()) != null; ) {
          String n = e.getName().replaceFirst("^\\./", "/");
          if (!n.startsWith(PREFIX + "/") || n.contains("..")) continue;
          File out = new File(usr, n.substring(PREFIX.length()));
          if (e.isDirectory()) { out.mkdirs(); continue; }
          out.getParentFile().mkdirs(); out.delete();
          if (e.isSymbolicLink()) Os.symlink(e.getLinkName().replace(PREFIX, usr.getPath()), out.getPath());
          else if (e.isLink()) { try (InputStream in = new FileInputStream(new File(usr, e.getLinkName().replaceFirst("^.*?files/usr", "")))) { copy(in, out); } }
          else copy(tar, out);
          if ((e.getMode() & 0111) != 0) out.setExecutable(true);
        }
      }
    }
  }
}
