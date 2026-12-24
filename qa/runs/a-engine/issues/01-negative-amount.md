# [결함] attempt의 큰 음수 금액에서 재생이 멈추는 오류

## 심각도(제안)

S3 - 표시 오류, 불편함. 게임의 칩이나 진행과는 관계없고, 시나리오를 재생하는 도구에서만 생깁니다.

## 찾은 곳

묶음 테스트(형식 문서의 경계 확인)

## 환경과 커밋

- 커밋: `998d93e9cd2a1032d42e93e62fc266954c81767a`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Scala 3.3.9

## 재현 순서와 시나리오 파일

1. 아래 내용을 `repro.json`으로 저장합니다.
2. 저장소 맨 위에서 `sbt "scenario/run <repro.json의 경로> <기록 파일의 경로>"`를 실행합니다.

```json
{
  "formatVersion": 1,
  "name": "attempt-very-negative-amount",
  "seats": [{ "seat": 1, "stack": 500 }, { "seat": 2, "stack": 500 }],
  "button": 1,
  "level": 2,
  "hands": [
    {
      "deck": [],
      "events": [
        { "type": "attempt", "id": "a", "seat": 1, "action": "raise", "amount": -2147483649 }
      ]
    }
  ]
}
```

## 기대 결과와 룰 번호

룰북이 아니라 [시나리오 파일의 형식](../../../../docs/scenario-format.md) 4절이 기준입니다.

- `attempt`는 "거절돼도 계속 재생하고 답을 기록"하는 사건이고, `amount`의 값은 "음수를 포함한 정수"입니다. 하한은 적혀 있지 않습니다.
- 그래서 재생이 끝까지 가고, `attempts.a.accepted`가 `false`여야 합니다. 0 이하의 금액에는 거절 코드가 정해져 있지 않으므로 `reason`은 어떤 값이어도 됩니다.

## 실제 결과

재생이 종료 코드 1로 끝나고 기록 파일이 생기지 않습니다. 화면에는 `hands[0].events[0]: amount는 -2147483648 이상입니다`가 나옵니다.

금액만 바꾸면 결과가 다릅니다.

| `amount` | 결과 |
|---|---|
| -2147483649 | 오류로 끝남, 기록 없음 |
| -2147483648 | 거절로 기록됨(`BELOW_MINIMUM`) |
| 2147483648 | 거절로 기록됨(`INSUFFICIENT_CHIPS`) |

## 증거

- [실행 결과](../evidence/negative-amount/output.txt)
- 시나리오: [재현](../evidence/negative-amount/repro.json), [음수 경계](../evidence/negative-amount/boundary.json), [큰 양수](../evidence/negative-amount/positive.json)

## 원인

추측: `scenario/src/main/scala/poker/scenario/Scenario.scala`의 214~219행이 금액을 읽을 때, 32비트 정수보다 큰 값은 끝 값으로 줄이지만 작은 값은 오류로 처리합니다. 바로 위 주석에는 넘는 값을 끝 값으로 줄인다고 적혀 있습니다.
