ThisBuild / scalaVersion := "3.8.0"
ThisBuild / organization := "com.histmersion.spike"
ThisBuild / version      := "0.1.0"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-source:future")

val kindlings = "0.3.1"
val sconfig   = "2.0.0"

lazy val api = project
  .in(file("api"))
  .settings(
    name := "histmersion-plugin-api",
    libraryDependencies ++= Seq(
      "org.ekrich"   %% "sconfig"                      % sconfig,
      "com.kubuszok" %% "kindlings-sconfig-derivation" % kindlings
    )
  )

val hostClasspath = taskKey[Unit]("Write the host's runtime classpath to target/host-classpath.txt")

lazy val host = project
  .in(file("host"))
  .dependsOn(api)
  .settings(
    name := "plugin-host",
    libraryDependencies += "org.scalameta" %% "munit" % "1.0.4" % Test,
    hostClasspath := Def.uncached {
      val conv = fileConverter.value
      val cp   = (Runtime / fullClasspath).value.map(a => conv.toPath(a.data).toFile)
      val out  = (ThisBuild / baseDirectory).value / "target" / "host-classpath.txt"
      IO.write(out, cp.mkString(java.io.File.pathSeparator))
    }
  )

lazy val hello = project
  .in(file("hello"))
  .dependsOn(api % Provided)
  .settings(name := "plugin-hello")

lazy val root = project.in(file(".")).aggregate(api, host, hello).settings(publish / skip := true)
