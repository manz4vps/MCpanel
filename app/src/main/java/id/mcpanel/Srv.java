package id.mcpanel;
import java.lang.Process;
import android.app.*; import android.content.Intent; import android.os.*;
import java.io.*; import java.util.*;

public class Srv extends Service {
  static Process proc; static long since; static final StringBuilder log = new StringBuilder();
  static synchronized void add(String s) { log.append(s).append('\n'); if (log.length() > 30000) log.delete(0, log.length() - 20000); }
  static synchronized String text() { return log.toString(); }
  static boolean running() { return proc != null && proc.isAlive(); }
  static void send(String c) {
    if (!running()) return;
    try { proc.getOutputStream().write((c + "\n").getBytes()); proc.getOutputStream().flush(); add("> " + c); }
    catch (IOException e) { add(e.toString()); }
  }
  public IBinder onBind(Intent i) { return null; }
  public int onStartCommand(Intent i, int f, int id) {
    if (i == null || running()) return START_NOT_STICKY;
    NotificationManager n = getSystemService(NotificationManager.class);
    n.createNotificationChannel(new NotificationChannel("s", "Server", NotificationManager.IMPORTANCE_LOW));
    startForeground(1, new Notification.Builder(this, "s").setContentTitle("Server Minecraft jalan").setSmallIcon(android.R.drawable.ic_media_play).build());
    PowerManager.WakeLock w = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "mc:srv");
    w.acquire();
    try {
      File dir = new File(i.getStringExtra("dir")), home = new File(i.getStringExtra("java")), usr = new File(getFilesDir(), "usr");
      List<String> c = new ArrayList<>(Arrays.asList(home + "/bin/java", "-Xms256M", "-Xmx" + i.getIntExtra("ram", 1024) + "M", "-Djava.io.tmpdir=" + getCacheDir()));
      String extra = i.getStringExtra("args").trim();
      if (!extra.isEmpty()) c.addAll(Arrays.asList(extra.split("\\s+")));
      c.addAll(Arrays.asList("-jar", i.getStringExtra("jar"), "nogui"));
      ProcessBuilder b = new ProcessBuilder(c).directory(dir).redirectErrorStream(true);
      b.environment().put("LD_LIBRARY_PATH", usr + "/lib:" + home + "/lib:" + home + "/lib/server");
      b.environment().put("HOME", dir.getPath());
      proc = b.start(); since = System.currentTimeMillis();
      new Thread(() -> {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
          for (String s; (s = r.readLine()) != null; ) add(s);
          add("[Server berhenti, kode " + proc.waitFor() + "]");
        } catch (Exception e) { add(e.toString()); }
        if (w.isHeld()) w.release();
        stopForeground(true); stopSelf();
      }).start();
    } catch (Exception e) { add("Gagal start: " + e); w.release(); stopForeground(true); stopSelf(); }
    return START_NOT_STICKY;
  }
}
