# [결함] 보이지 않는 글자만으로 된 닉네임을 받아들이는 문제

## 심각도(제안)

S3 - 표시 오류. 이름이 빈 자리가 여러 개 생겨 누구인지 알 수 없습니다.

## 찾은 곳

기능 테스트(방)

## 환경과 커밋

- 커밋: `451a22ecc190c0020c77a0563876d099139c91b7`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2

## 재현 순서

서버를 켜고 아래를 실행합니다.

```bash
B=http://127.0.0.1:8080
curl -s -X POST -H 'content-type: application/json' -d '{"nickname":"\u200b"}' $B/api/rooms    # 폭이 0인 빈칸
curl -s -X POST -H 'content-type: application/json' -d '{"nickname":"\u00a0"}' $B/api/rooms    # 줄을 바꾸지 않는 빈칸
curl -s -X POST -H 'content-type: application/json' -d '{"nickname":"\u3000"}' $B/api/rooms    # 전각 빈칸(비교)
```

화면에서도 됩니다. 첫 화면의 닉네임 칸에 U+200B 하나를 붙여 넣고 방을 만듭니다.

## 기대 결과와 기준

설계서 4절: 닉네임은 1~10자. `server/README.md`: 앞뒤 빈칸을 뺀 1~10자.

보통 빈칸(`"   "`)과 전각 빈칸은 `INVALID_NICKNAME`으로 거절합니다. 화면에 아무것도 보이지 않는 이름도 똑같이 거절해야 합니다.

## 실제 결과

앞의 두 요청은 200이고 방이 만들어집니다. 세 번째는 400 `INVALID_NICKNAME`입니다.

한 방에 U+200B 하나, U+00A0 하나, U+200B 두 개인 사람이 함께 들어올 수 있습니다. 대기실에는 `1번`, `2번`, `3번` 뒤에 이름이 비어 보입니다.

## 증거

캡처: `evidence/blank-names.png`(대기실의 1~3번 자리에 이름이 없음)

## 원인

추측: 앞뒤 빈칸을 빼는 함수가 U+00A0과 U+200B를 빈칸으로 보지 않습니다.
