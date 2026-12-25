# [결함] 저장소가 멈췄을 때의 500 응답이 문서와 다른 문제

## 심각도(제안)

S4 - 사소한 모양이나 문구. 화면은 이 응답을 따로 처리합니다.

## 찾은 곳

기능 테스트(저장과 복구)

## 환경과 커밋

- 커밋: `451a22ecc190c0020c77a0563876d099139c91b7`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)
- Playwright 1.66.1의 Chromium과 WebKit 27.2

## 재현 순서

```bash
docker compose pause cassandra
curl -si -m 10 -X POST -H 'content-type: application/json' -d '{"nickname":"a"}' http://127.0.0.1:8080/api/rooms
docker compose unpause cassandra
```

## 기대 결과와 기준

`server/README.md`의 "방 (HTTP)": 본문과 응답은 JSON이고, 실패하면 `{"error": "코드"}`를 돌려줍니다. 저장 결과를 알 수 없는 경우가 예외라면 문서에 적혀 있어야 합니다.

## 실제 결과

5초쯤 뒤에 상태 500과 글자 `There was an internal server error.`가 옵니다. JSON이 아니고, 문서의 오류 표에도 500이 없습니다. `GET /api/rooms/{code}`도 같습니다.

## 증거

따로 두 번 멈춰 모두 같았습니다(`evidence/outage-14s.txt`, `outage-8s.txt`).

## 원인

추측: 액터의 답을 기다리다 시간이 넘으면 Pekko HTTP의 기본 오류 처리가 답합니다. 구현한 쪽이 알려진 문제로 적은 것과 같습니다.
