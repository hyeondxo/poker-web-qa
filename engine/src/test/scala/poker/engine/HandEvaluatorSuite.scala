package poker.engine

import HandCategory.*

class HandEvaluatorSuite extends munit.FunSuite:

  private def cards(text: String): Vector[Card] =
    text.split(" ").toVector.map(Card.parse(_).get)

  private def value(text: String): HandValue = HandEvaluator.evaluate(cards(text)).value

  test("R16 7장에서 가장 높은 5장을 고른다"):
    val hand = HandEvaluator.evaluate(cards("As Ks Qs Js Ts 2d 2c"))
    assertEquals(hand.value, HandValue(StraightFlush, List(14)))
    assertEquals(hand.bestFive, cards("As Ks Qs Js Ts"))

  test("R16 순위는 스트레이트 플러시부터 하이카드까지다"):
    val fromLowest = List(
      "As Kd 9h 7c 5s 3d 2h" -> HighCard,
      "As Ad 9h 7c 5s 3d 2h" -> OnePair,
      "As Ad 9h 9c 5s 3d 2h" -> TwoPair,
      "As Ad Ah 9c 5s 3d 2h" -> ThreeOfAKind,
      "9s 8d 7h 6c 5s Ad Ah" -> Straight,
      "As 9s 7s 5s 3s Kd Kh" -> Flush,
      "As Ad Ah 9c 9s 3d 2h" -> FullHouse,
      "As Ad Ah Ac 9s 9d 9h" -> FourOfAKind,
      "9s 8s 7s 6s 5s Ad Ah" -> StraightFlush
    )
    assertEquals(fromLowest.map((text, _) => value(text).category), fromLowest.map(_._2))
    val values = fromLowest.map((text, _) => value(text))
    assertEquals(values.sorted, values)

  test("R16 A-2-3-4-5는 2-3-4-5-6보다 낮은 스트레이트다"):
    val wheel = value("As 2d 3h 4c 5s Kd Kh")
    val sixHigh = value("2d 3h 4c 5s 6s Kd Kh")
    assertEquals(wheel.category, Straight)
    assertEquals(sixHigh.category, Straight)
    assert(wheel < sixHigh)

  test("R16 Q-K-A-2-3은 스트레이트가 아니다"):
    assertEquals(value("Qs Kd Ah 2c 3s 8d 9h").category, HighCard)

  test("R16 무늬에는 높고 낮음이 없고 키커까지 같으면 비긴다"):
    assertEquals(value("As Kd 9h 7c 5s 3d 2h").compare(value("Ac Kh 9s 7d 5h 3c 2s")), 0)
    assert(value("As Ad Kh 7c 5s 3d 2h") > value("Ac Ah Qs 7d 5h 3c 2s"))

  test("R16 트리플이 두 개면 낮은 쪽을 페어로 쓰는 풀하우스다"):
    assertEquals(value("8s 8d 8h 5c 5s 5d 2h"), HandValue(FullHouse, List(8, 5)))
