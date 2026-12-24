# 08. 쇼다운과 칩 분배 (기능 6)

2026-12-25.

- **시킨 것:** R14, R15, R17~R20. 전체 지시: [prompts/03-engine.md](prompts/03-engine.md)
- **AI의 결과:** 베팅이 끝나면 환불, 공개, 남은 보드, 팟 분배(마지막 사이드팟부터), 핸드 종료 이벤트를 만듭니다(`Showdown`).
- **AI가 정한 것:** 올인 공개는 버튼의 왼쪽부터 한 이벤트로 냅니다. 올인인지는 환불받기 전의 칩으로 봅니다. 팟 하나마다 `PotAwarded` 하나를 내고, 나눠 준 금액을 따로 세어 어느 이벤트 뒤에도 칩의 합이 같게 했습니다.
- **구현한 모델:** Claude Sonnet 5.6. 커밋의 `Co-Authored-By` 줄은 지시서에 정한 이름을 따르므로 실제 구현 모델과 다릅니다.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** `sbt scalafmtCheckAll scalafmtSbtCheck dependencyLockCheck engine/checkRuntimeDependencies testFull` 통과. 무작위 핸드는 미확인.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
