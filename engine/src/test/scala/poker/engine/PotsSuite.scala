package poker.engine

class PotsSuite extends munit.FunSuite:

  // A=1, B=2, C=3, D=4

  test("R12 아무도 맞추지 않은 금액을 돌려준다"):
    assertEquals(Pots.uncalled(Map(1 -> 1000, 2 -> 400)), Some(Refund(1, 600)))
    assertEquals(Pots.uncalled(Map(1 -> 400, 2 -> 400)), None)

  test("R12 두 번째 금액에는 폴드한 사람이 낸 금액도 들어간다"):
    val committed = Map(1 -> 1400, 2 -> 700, 3 -> 400)
    assertEquals(Pots.uncalled(committed), Some(Refund(1, 700)))
    assertEquals(
      Pots.build(committed.updated(1, 700), folded = Set(2)),
      Vector(Pot(1200, Vector(1, 3)), Pot(600, Vector(1)))
    )

  test("R13 올인 금액이 적은 사람부터 층을 나누고 폴드한 칩은 아래층부터 채운다"):
    val committed = Map(1 -> 500, 2 -> 1200, 3 -> 1200, 4 -> 100)
    assertEquals(
      Pots.build(committed, folded = Set(4)),
      Vector(Pot(1600, Vector(1, 2, 3)), Pot(1400, Vector(2, 3)))
    )
    assertEquals(
      Pots.build(committed.updated(4, 700), folded = Set(4)),
      Vector(Pot(2000, Vector(1, 2, 3)), Pot(1600, Vector(2, 3)))
    )

  test("라운드 도중의 팟은 올인한 사람의 금액에서만 나눈다"):
    assertEquals(
      Pots.inProgress(Map(2 -> 50, 3 -> 100, 4 -> 1000), folded = Set.empty, allIn = Set(4)),
      Vector(Pot(1150, Vector(2, 3, 4)))
    )

  test("모두 맞춘 뒤의 라운드 도중 팟은 나눠 줄 팟과 같다"):
    // R13의 예시: D가 700을 내고 폴드, A 올인 500, B 올인 1,200, C 콜 1,200
    val committed = Map(1 -> 500, 2 -> 1200, 3 -> 1200, 4 -> 700)
    assertEquals(
      Pots.inProgress(committed, folded = Set(4), allIn = Set(1, 2)),
      Pots.build(committed, folded = Set(4))
    )
