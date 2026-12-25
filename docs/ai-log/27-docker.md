# 27. Docker 실행 (기능 24)

2026-12-25.

- **시킨 것:** `docker compose up` 하나로 화면, 서버, Cassandra. arm64와 amd64, 메모리 합계 4GB 이하, 바깥 포트는 게임 주소 하나, Wi-Fi 주소를 넣으면 초대 링크와 QR이 그 주소. 전체 지시: [prompts/19-online-and-finish.md](prompts/19-online-and-finish.md)
- **AI의 결과:** 화면과 jar를 빌드 컴퓨터의 아키텍처에서 만들고 실행 단계만 대상 아키텍처로 둔 `Dockerfile`, 게임 전체의 `compose.yaml`, 개발용 `compose.dev.yaml`. 서버가 화면의 정적 파일도 냅니다.
- **AI가 정한 것:** 개발용 Cassandra의 켜는 명령을 `docker compose -f compose.dev.yaml up -d --wait`로 바꿨습니다(기본 compose는 Cassandra를 열지 않음). 게임 포트는 모든 주소에 엽니다(휴대폰 접속). 기본 이미지는 태그와 다이제스트로 고정했습니다.
- **구현한 모델:** Claude Sonnet 5.6.
- **사람이 고치거나 버린 것과 이유:** 없음
- **확인 방법:** 새로 clone한 폴더에서 README의 명령(빈 볼륨, 이미지 새로 빌드)으로 켜 바로 시작으로 핸드를 끝내고, 핸드 중간에 `docker compose down`·`up` 전후의 카드, 칩, 팟, 차례가 같은 것을 확인했습니다. 메모리는 app 268MiB, Cassandra 1.62GiB(합 1.9GiB). 컨테이너 네트워크를 `internal`로 막고 `--pull never --no-build`로 켜지는 것, arm64 실행과 amd64 빌드·에뮬레이션 실행을 확인했습니다.
- **알려진 문제:** 실제 iPhone과 실제 amd64 컴퓨터에서는 확인하지 않았습니다. 노트북의 인터넷 자체를 끊고 해 보지는 않았습니다.
- **독립 리뷰:** 하지 않음(통합 QA 뒤에 한 번 함)
- **PR:** 이 파일이 들어간 PR
