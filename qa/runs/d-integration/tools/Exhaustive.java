import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.stream.*;
import poker.engine.*;
import scala.collection.immutable.VectorBuilder;

/** 52장에서 고른 7장 조합 133,784,560개를 모두 엔진의 판정기로 세어 알려진 수와 비교한다. */
public class Exhaustive {
  static final String[] NAMES = {"하이카드","원페어","투페어","트리플","스트레이트","플러시","풀하우스","포카드","스트레이트 플러시"};
  static final long[] KNOWN = {23294460L,58627800L,31433400L,6461620L,6180020L,4047644L,3473184L,224848L,41584L};

  public static void main(String[] args) {
    var deck = new Card[52];
    for (int i = 0; i < 52; i++) deck[i] = (Card) Deck.standard().apply(i);
    long start = System.nanoTime();
    var total = new AtomicLongArray(9);
    var pairs = new ArrayList<int[]>();
    for (int a = 0; a < 46; a++) for (int b = a + 1; b < 47; b++) pairs.add(new int[]{a, b});
    Collections.shuffle(pairs, new Random(1)); // 일을 고르게 나누기 위한 순서일 뿐 결과와 관계없다.
    var done = new AtomicInteger();
    pairs.parallelStream().forEach(p -> {
      var n = new long[9];
      for (int c = p[1] + 1; c < 48; c++) for (int d = c + 1; d < 49; d++) for (int e = d + 1; e < 50; e++)
        for (int f = e + 1; f < 51; f++) for (int g = f + 1; g < 52; g++) {
          var v = new VectorBuilder<Card>();
          v.addOne(deck[p[0]]); v.addOne(deck[p[1]]); v.addOne(deck[c]); v.addOne(deck[d]); v.addOne(deck[e]); v.addOne(deck[f]); v.addOne(deck[g]);
          n[HandEvaluator.evaluate(v.result()).value().category().ordinal()]++;
        }
      for (int i = 0; i < 9; i++) total.addAndGet(i, n[i]);
      int k = done.incrementAndGet();
      if (k % 100 == 0) System.err.println(k + "/" + pairs.size() + " " + (System.nanoTime() - start) / 1000000000L + "초");
    });
    long sum = 0; boolean ok = true;
    for (int i = 8; i >= 0; i--) {
      long n = total.get(i); sum += n; ok &= n == KNOWN[i];
      System.out.println(NAMES[i] + "\t엔진 " + n + "\t알려진 수 " + KNOWN[i] + "\t" + (n == KNOWN[i] ? "같음" : "다름"));
    }
    ok &= sum == 133784560L;
    System.out.println("합계\t" + sum + "\t" + (ok ? "모두 같음" : "다른 값이 있음") + "\t" + (System.nanoTime() - start) / 1000000000L + "초");
    System.exit(ok ? 0 : 1);
  }
}
