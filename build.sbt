// 모듈 세 개: engine(순수 룰 계산), scenario(시나리오 재생), server(HTTP).
// 3.9.0 LTS는 sbt 2.1.4가 안에서 쓰는 Scala와 버전이 같아 dependencyLock이 실패한다(sbt/sbt#9184).
// 그래서 Pekko 2.0도 빌드에 쓰는 3.3 LTS를 쓴다.
ThisBuild / scalaVersion := "3.3.9"
ThisBuild / organization := "poker"
ThisBuild / version := "0.1.0-SNAPSHOT"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked", "-Werror")

val munit = "org.scalameta" %% "munit" % "1.3.7" % Test
val pekkoVersion = "2.0.0"
val pekkoHttpVersion = "2.0.1"
val pekkoCassandraVersion = "2.0.0"

lazy val root = (project in file("."))
  .aggregate(engine, scenario, server)
  .settings(
    name := "poker-web-qa",
    publish / skip := true
  )

val checkRuntimeDependencies =
  taskKey[Unit]("실행 의존성이 Scala 표준 라이브러리뿐인지 확인한다")

// 외부 실행 라이브러리에 의존하지 않는다. 테스트 라이브러리만 허용한다.
lazy val engine = (project in file("engine"))
  .settings(
    name := "poker-engine",
    libraryDependencies += munit,
    checkRuntimeDependencies := Def.uncached {
      val external = update.value.configurations
        .filter(c => Set("compile", "runtime").contains(c.configuration.name))
        .flatMap(_.modules.map(_.module))
        .filterNot(_.organization == "org.scala-lang")
        .distinct
      if (external.nonEmpty) sys.error(s"engine의 외부 실행 의존성: ${external.mkString(", ")}")
    }
  )

// 시나리오 파일을 읽어 engine에서 재생한다. JSON 라이브러리는 engine에 넣지 않고 여기에 둔다.
lazy val scenario = (project in file("scenario"))
  .dependsOn(engine)
  .settings(
    name := "poker-scenario",
    libraryDependencies ++= Seq("com.lihaoyi" %% "ujson" % "4.4.3", munit),
    Compile / run / fork := true,
    // 파일 경로는 저장소 맨 위를 기준으로 읽는다.
    Compile / run / baseDirectory := (ThisBuild / baseDirectory).value,
    Compile / run / outputStrategy := Some(StdoutOutput)
  )

// Docker 이미지에 넣을 jar(프로젝트와 라이브러리)를 target/docker-libs에 모은다.
val dockerLibs = taskKey[Unit]("실행에 필요한 jar를 한 폴더에 모은다")

lazy val server = (project in file("server"))
  .dependsOn(engine, scenario)
  .settings(
    name := "poker-server",
    libraryDependencies ++= Seq(
      "org.apache.pekko" %% "pekko-actor-typed" % pekkoVersion,
      "org.apache.pekko" %% "pekko-stream" % pekkoVersion,
      "org.apache.pekko" %% "pekko-http" % pekkoHttpVersion,
      "com.lihaoyi" %% "ujson" % "4.4.3",
      "org.apache.pekko" %% "pekko-stream-typed" % pekkoVersion,
      "org.apache.pekko" %% "pekko-persistence-typed" % pekkoVersion,
      "org.apache.pekko" %% "pekko-persistence-cassandra" % pekkoCassandraVersion,
      "ch.qos.logback" % "logback-classic" % "1.6.10" % Runtime,
      "org.apache.pekko" %% "pekko-actor-testkit-typed" % pekkoVersion % Test,
      "org.apache.pekko" %% "pekko-persistence-testkit" % pekkoVersion % Test,
      munit
    ),
    Compile / run / fork := true,
    // 명령이 읽고 쓰는 파일의 경로는 저장소 맨 위를 기준으로 한다.
    Compile / run / baseDirectory := (ThisBuild / baseDirectory).value,
    dockerLibs := Def.uncached {
      val converter = fileConverter.value
      val target = (ThisBuild / baseDirectory).value / "target" / "docker-libs"
      IO.delete(target)
      (Runtime / fullClasspathAsJars).value.foreach { entry =>
        val jar = converter.toPath(entry.data).toFile
        IO.copyFile(jar, target / jar.getName)
      }
    },
    // 실행할 수 있는 main이 둘이라 `server/run`은 서버를 켠다.
    Compile / run / mainClass := Some("poker.server.runServer")
  )
