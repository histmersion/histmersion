import java.nio.file.Path
import java.util.concurrent.TimeoutException

import histmersion.enforcement.TimeoutThreadDump.*

scalaVersion := sys.env("SCALA_VERSION")

libraryDependencies += "org.scalameta" %% "munit" % sys.env("MUNIT_VERSION") % Test

Test / fork := true

histmersion.enforcement.TimeoutThreadDump.settings

lazy val timeoutLaws = taskKey[Unit]("the laws of the timeout detection")

timeoutLaws := {
  val timeout = new TimeoutException("test timed out after 30 seconds")
  val laws = Seq(
    "munit's timeout is a timeout" -> causes(timeout).exists(timeoutMessage),
    "a timeout wrapped as a cause is a timeout" -> causes(new RuntimeException("wrapped", timeout))
      .exists(timeoutMessage),
    "the fork's rendering of a timeout is a timeout" ->
      timeoutMessage("java.util.concurrent.TimeoutException: test timed out after 30 seconds"),
    "another TimeoutException is no test timeout" ->
      !causes(new TimeoutException("connection timed out")).exists(timeoutMessage),
    "an assertion naming a timeout is no test timeout" ->
      !causes(new AssertionError("test timed out after 30 seconds")).exists(timeoutMessage),
    "a cyclic cause chain ends" -> {
      val first = new RuntimeException("first")
      val second = new RuntimeException("second", first)
      first.initCause(second)
      causes(first).size <= 16
    },
    "jcmd is looked up beside the fork's java" ->
      (jcmd(Path.of("/jdk/bin/java")) == Path.of("/jdk/bin/jcmd"))
  )
  laws.foreach { case (law, holds) => println(s"${if holds then "ok  " else "FAIL"} timeout: $law") }
  if laws.exists(!_._2) then sys.error("a law of the timeout detection does not hold")
}
