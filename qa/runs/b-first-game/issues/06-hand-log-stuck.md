# [결함] 핸드 기록이 서버를 다시 켤 때까지 계속 실패하는 문제

## 심각도(제안)

S3 - 게임은 그대로 진행되지만, 그동안 끝난 핸드의 기록이 남지 않고 나중에도 채워지지 않습니다. 조건은 좁습니다(서버를 켠 뒤 핸드 기록을 처음 쓰거나 읽을 때 저장소가 답하지 않음).

## 찾은 곳

재확인 중에 구현한 쪽의 추정을 확인하다가 찾음

## 환경과 커밋

- 커밋: `95091567e508be9a7ee377635a50cc79d46d2afa`(추적 중인 파일에 변경 없음)
- macOS 26.7.1(arm64), OpenJDK 21.0.11, sbt 2.1.4, Node.js 26.12.1, Cassandra 5.0.9(저장소의 compose)

## 재현 순서

**서버를 막 켠 상태**여야 합니다. 핸드가 하나라도 끝났거나 핸드 기록을 조회했으면 서버를 다시 켭니다. 저장소 맨 위에서 bash로 실행합니다.

```bash
J='content-type: application/json'
A=$(curl -s -X POST -H "$J" -d '{"nickname":"a"}' http://127.0.0.1:8080/api/rooms)
CODE=$(echo "$A" | sed 's/.*"code":"\([A-Z0-9]*\)".*/\1/')
docker compose pause cassandra
curl -s -w ' %{http_code}\n' "http://127.0.0.1:8080/api/rooms/$CODE/hands"      # 핸드 기록의 첫 사용. 500
docker compose unpause cassandra
for i in 1 2 3 4 5 6; do
  sleep 5
  curl -s -o /dev/null -w '방 만들기 %{http_code}, ' -X POST -H "$J" -d '{"nickname":"b"}' http://127.0.0.1:8080/api/rooms
  curl -s -w ' %{http_code}\n' "http://127.0.0.1:8080/api/rooms/$CODE/hands"
done
```

기록이 사라지는 것까지 보려면, 이 상태에서 사람 2명의 방을 시작해 첫 차례에 폴드하고(핸드 1이 끝남) 서버를 다시 켠 뒤 그 방의 `/hands`를 조회합니다.

## 기대 결과와 기준

- 설계서의 저장 항목: 핸드가 끝나면 분석용 표 `hand_summary`와 `hand_actions`에 쓴다.
- `server/README.md`: `RESULT_UNKNOWN`은 조회에서 "지금 읽지 못했다는 뜻"이고, 저장소가 다시 답하면 몇 초 안에 방이 돌아온다.

저장소가 돌아오면 핸드 기록의 쓰기와 조회도 다시 되어야 합니다.

## 실제 결과

- 저장소가 돌아온 뒤 방 만들기는 바로 200인데, `/hands`는 계속 500 `{"error":"RESULT_UNKNOWN"}`입니다. 30초와 58초 동안 지켜봤고 한 번도 성공하지 않았습니다.
- 새로 만든 방의 `/hands`와 `/actions`도 500입니다. 서버 전체의 문제입니다.
- 게임은 정상으로 진행됩니다. 그동안 끝난 핸드마다 서버 로그에 `핸드 기록을 쓰지 못했습니다`가 남습니다.
- 서버를 다시 켜면 조회가 200으로 돌아오지만 목록은 `{"hands":[]}`입니다. 그동안 끝난 핸드 1은 `poker.hand_summary` 표에도 없습니다.
- 비교: 멈추기 전에 `/hands`를 한 번 조회해 두면, 같은 순서로 해도 저장소가 돌아온 뒤 바로 200이고 핸드 1도 기록됩니다.

## 증거

서버를 매번 새로 켜고 세 번 돌려 모두 같은 결과였습니다. 그중 두 번은 핸드를 끝내 기록이 없는 것까지 확인했고, 한 번은 위의 `curl` 재현입니다. 비교 조건은 한 번 돌렸습니다.

## 원인

추측: `CassandraHandLog`의 `private lazy val ready: Future[Done]`이 키 공간과 표를 만드는데, 첫 시도가 실패하면 실패한 `Future`를 그대로 기억합니다. 쓰기와 조회가 모두 이 값을 거치므로 다시 시도하지 않습니다. 이 부분은 앞 묶음의 수정에서 바뀌지 않아 전부터 있던 문제로 보입니다.
