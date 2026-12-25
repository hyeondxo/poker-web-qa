import java.io.*; import java.security.SecureRandom; import java.util.*; import java.util.stream.IntStream;
import poker.engine.*; import poker.server.Dice;

/** 서버가 덱을 만들 때 부르는 함수(Dice.deck)를 여러 번 불러 카드가 위치마다 나온 횟수를 세고 카이제곱 값을 구한다.
 *  인자: <game|naive> <횟수> <기준값> <출력 CSV>.  naive는 계산이 치우침을 잡는지 보려고 도구 안에서만 만든 틀린 셔플이다. */
public class ShuffleStats {
  public static void main(String[] a) throws Exception {
    boolean game = a[0].equals("game"); long n = Long.parseLong(a[1]); double limit = Double.parseDouble(a[2]); int parts = 12;
    var index = new HashMap<Card, Integer>(); var std = Deck.standard(); for (int i = 0; i < 52; i++) index.put((Card) std.apply(i), i);
    long t0 = System.currentTimeMillis();
    long[][] all = IntStream.range(0, parts).parallel().mapToObj(p -> {
      long[] c = new long[2704]; long m = n / parts + (p < n % parts ? 1 : 0); var random = new SecureRandom(); var dice = new Dice(new SecureRandom());
      for (long k = 0; k < m; k++) {
        if (game) { var d = dice.deck(); if (d.size() != 52) throw new IllegalStateException("장수"); long seen = 0; for (int i = 0; i < 52; i++) { int x = index.get((Card) d.apply(i)); seen |= 1L << x; c[x * 52 + i]++; } if (Long.bitCount(seen) != 52) throw new IllegalStateException("중복"); }
        else { int[] d = new int[52]; for (int i = 0; i < 52; i++) d[i] = i; for (int i = 0; i < 52; i++) { int j = random.nextInt(52), t = d[i]; d[i] = d[j]; d[j] = t; } for (int i = 0; i < 52; i++) c[d[i] * 52 + i]++; }
      }
      return c;
    }).toArray(long[][]::new);
    long[] c = new long[2704]; long total = 0; for (var x : all) for (int i = 0; i < 2704; i++) { c[i] += x[i]; total += x[i]; }
    if (total != n * 52) throw new IllegalStateException("센 수가 다름 " + total);
    double e = n / 52.0, x2 = 0, worst = 0; int at = 0; for (int i = 0; i < 2704; i++) { double d = c[i] - e; x2 += d * d / e; if (Math.abs(d) > worst) { worst = Math.abs(d); at = i; } } x2 *= 51 / 52.0;
    try (var out = new PrintWriter(a[3])) { out.print("card"); for (int i = 1; i <= 52; i++) out.print(",p" + i); out.println(); for (int r = 0; r < 52; r++) { out.print(std.apply(r)); for (int i = 0; i < 52; i++) out.print("," + c[r * 52 + i]); out.println(); } }
    System.out.printf("%s 셔플 %,d번(덱마다 52장이 모두 다름), 칸 2,704개, 기대 횟수 %.1f, X2 = %.2f, 기준 %.2f, 자유도 2601 -> %s%n", game ? "게임의" : "일부러 틀린", n, e, x2, limit, x2 <= limit ? "기준 안" : "기준을 넘음");
    System.out.printf("참고: 가장 많이 벗어난 칸 %s의 %d번째 위치 %d번(기대와 %+.2f 표준편차), %.0f초%n", std.apply(at / 52), at % 52 + 1, c[at], (c[at] - e) / Math.sqrt(e * 51 / 52), (System.currentTimeMillis() - t0) / 1000.0);
  }
}
