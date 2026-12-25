# 화면, 서버를 하나의 이미지로 만든다. `docker compose up`이 쓴다.
# 화면의 정적 파일과 JVM의 jar는 아키텍처와 무관해서 빌드 단계는 빌드하는 컴퓨터의 아키텍처에서 돌고(BUILDPLATFORM),
# 마지막 실행 단계만 대상 아키텍처(amd64, arm64)의 이미지를 쓴다.

FROM --platform=$BUILDPLATFORM node:26.15.1-alpine@sha256:5f34ae846dc28d3666d2929d94301a3cf79ca946c36f467525ee869dfb171e33 AS web
WORKDIR /src/web
# Node 26에는 corepack이 없어 pnpm을 직접 깐다.
RUN npm install -g pnpm@10.33.0
COPY web/package.json web/pnpm-lock.yaml ./
RUN pnpm install --frozen-lockfile
COPY web/ ./
RUN pnpm build

FROM --platform=$BUILDPLATFORM eclipse-temurin:21.0.13.1_2-jdk@sha256:a23dfdaf46f0fed2a5332565fe504fc02cfe0149ca68f6a58722ab96020cf68d AS server
RUN curl -fsSL -o /tmp/sbt.tgz https://github.com/sbt/sbt/releases/download/v2.1.4/sbt-2.1.4.tgz \
  && echo '1b767fcb1627d05eb1ede04f2287b182ba053d17f1b4f768e14c8cc0e2d85405  /tmp/sbt.tgz' | sha256sum -c - \
  && tar -xzf /tmp/sbt.tgz -C /opt
ENV PATH="/opt/sbt/bin:$PATH"
WORKDIR /src
COPY .sbtopts build.sbt ./
COPY project/ project/
COPY engine/ engine/
COPY scenario/ scenario/
COPY server/ server/
RUN sbt server/dockerLibs

FROM eclipse-temurin:21.0.13.1_2-jre@sha256:29a28010cbba870b62ada5c495c258393aef8476c9ba886059de4901024bbd6b
WORKDIR /app
COPY --from=server /src/target/docker-libs/ lib/
COPY --from=web /src/web/dist/ web/
# 개발 실행과 같은 경로로 테스트 모드를 켤 수 있게 둔다.
COPY server/test-mode.conf server/test-mode.conf
USER 10001
ENV POKER_HOST=0.0.0.0 POKER_WEB_DIR=/app/web
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=3s --start-period=60s --retries=20 CMD curl -fsS http://127.0.0.1:8080/health || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-cp", "/app/lib/*", "poker.server.runServer"]
