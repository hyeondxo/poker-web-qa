import java.io.*;
import java.util.*;
import poker.engine.*;
import scala.collection.immutable.VectorBuilder;

/** 보드 5장을 함께 쓰는 두 사람의 승패를 엔진으로 구해 한 줄씩 쓴다. 인자: <쌍의 수> <시드> <출력 파일>
 *  한 줄: 카드 9장의 번호(손패 2, 손패 2, 보드 5; 숫자*4+무늬, 무늬는 c d h s) 와 결과(1, 0, -1).
 *  엔진이 돌려준 5장이 7장 안의 서로 다른 카드이고, 그 5장만 다시 판정해도 같은 값인지도 본다. */
public class PairSample {
  static scala.collection.immutable.Vector<Card> vec(Card... cs) {
    var v = new VectorBuilder<Card>(); for (var c : cs) v.addOne(c); return v.result();
  }
  static int badFive = 0;
  static HandValue eval(Card... cs) {
    var r = HandEvaluator.evaluate(vec(cs)); var five = new Card[r.bestFive().size()];
    for (int i = 0; i < five.length; i++) five[i] = (Card) r.bestFive().apply(i);
    boolean ok = five.length == 5 && new HashSet<>(List.of(five)).size() == 5 && List.of(cs).containsAll(List.of(five))
      && HandEvaluator.evaluate(vec(five)).value().equals(r.value());
    if (!ok) badFive++;
    return r.value();
  }
  public static void main(String[] a) throws Exception {
    int n = Integer.parseInt(a[0]); var random = new Random(Long.parseLong(a[1])); var idx = new int[52];
    try (var out = new PrintWriter(new BufferedWriter(new FileWriter(a[2])))) {
      for (int k = 0; k < n; k++) {
        for (int i = 0; i < 52; i++) idx[i] = i;
        var c = new Card[9]; var line = new StringBuilder();
        for (int i = 0; i < 9; i++) {
          int j = i + random.nextInt(52 - i); int t = idx[i]; idx[i] = idx[j]; idx[j] = t;
          c[i] = (Card) Deck.standard().apply(idx[i]); line.append(idx[i]).append(' ');
        }
        int r = eval(c[0], c[1], c[4], c[5], c[6], c[7], c[8]).compare(eval(c[2], c[3], c[4], c[5], c[6], c[7], c[8]));
        out.println(line.append(Integer.signum(r)));
      }
    }
    System.out.println("쌍 " + n + ", 시드 " + a[1] + ", 가장 높은 5장이 잘못된 패 " + badFive);
  }
}
