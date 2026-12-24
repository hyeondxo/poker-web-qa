package poker.engine

class CardSuite extends munit.FunSuite:

  test("덱은 서로 다른 52장이고 기본 순서는 2c 2d 2h 2s로 시작한다"):
    assertEquals(Deck.standard.size, 52)
    assertEquals(Deck.standard.distinct.size, 52)
    assertEquals(Deck.standard.take(5).map(_.toString), Vector("2c", "2d", "2h", "2s", "3c"))

  test("두 글자 표기를 읽고 다시 같은 글자로 쓴다"):
    assertEquals(Card.parse("Ts"), Some(Card(Rank.Ten, Suit.Spades)))
    assertEquals(Deck.standard.flatMap(card => Card.parse(card.toString)), Deck.standard)
    assertEquals(Card.parse("10s"), None)
    assertEquals(Card.parse("Ax"), None)

  test("셔플은 받은 난수로 Fisher-Yates를 돌려 같은 입력이면 같은 결과를 낸다"):
    val cards = Deck.standard.take(3)
    // 늘 0을 고르면: (i=2) 0번과 2번 교환, (i=1) 0번과 1번 교환
    assertEquals(Deck.shuffle(cards, _ => 0), Vector(cards(1), cards(2), cards(0)))
    // 늘 자기 자리를 고르면 그대로
    assertEquals(Deck.shuffle(cards, bound => bound - 1), cards)

  test("셔플한 덱은 같은 52장이다"):
    val random = new java.util.Random(1L)
    val shuffled = Deck.shuffle(Deck.standard, random.nextInt(_))
    assertNotEquals(shuffled, Deck.standard)
    assertEquals(shuffled.toSet, Deck.standard.toSet)
    assertEquals(shuffled.size, 52)
