import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;

/** 한 JVM에서 시나리오를 여러 개 재생한다. 표준 입력 한 줄이 시나리오 하나, 표준 출력 한 줄이 기록 하나다.
 *  저장소의 재생 코드(Scenario.parse, Replay.run)를 그대로 부른다. */
public class ReplayBatch {
  static String esc(String s) { return new ujson.Str(s).toString(); }

  static String replay(String line) {
    try {
      var parsed = poker.scenario.Scenario.parse(line);
      if (parsed.isLeft()) return "{\"error\":" + esc("읽기: " + parsed.left().toOption().get()) + "}";
      var record = poker.scenario.Replay.run(parsed.toOption().get());
      if (record.isLeft()) return "{\"error\":" + esc("재생: " + record.left().toOption().get()) + "}";
      return "{\"record\":" + record.toOption().get().toString() + "}";
    } catch (Throwable t) {
      var at = t.getStackTrace().length > 0 ? t.getStackTrace()[0].toString() : "";
      return "{\"error\":" + esc("예외: " + t + " @ " + at) + "}";
    }
  }

  public static void main(String[] a) throws Exception {
    var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    var out = new PrintStream(new FileOutputStream(FileDescriptor.out), false, "UTF-8");
    var pool = Executors.newSingleThreadExecutor(r -> { var t = new Thread(r); t.setDaemon(true); return t; });
    for (String line; (line = in.readLine()) != null; ) {
      final String text = line;
      var job = pool.submit(() -> replay(text));
      String answer;
      try { answer = job.get(60, TimeUnit.SECONDS); }
      catch (TimeoutException e) { out.println("{\"error\":\"60초 안에 끝나지 않음\"}"); out.flush(); System.exit(2); return; }
      out.println(answer); out.flush();
    }
  }
}
