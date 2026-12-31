import scala.concurrent.duration.DurationInt

scalaVersion := sys.env("SCALA_VERSION")

enablePlugins(ScalaJSPlugin)

Test / scalacOptions += "-scalajs"

libraryDependencies += "org.scalameta" %% "munit" % sys.env("MUNIT_VERSION") % Test

histmersion.enforcement.JsTestTimeLimit.settings

Test / histmersion.enforcement.JsTestTimeLimit.limit := sys.env("LIMIT_SECONDS").toInt.seconds
