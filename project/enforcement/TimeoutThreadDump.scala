package histmersion.enforcement

import java.nio.file.{Files, Path}
import java.util.concurrent.TimeUnit

import scala.jdk.CollectionConverters.*
import scala.jdk.OptionConverters.*
import scala.util.Try

import sbt.*
import sbt.Keys.*
import sbt.testing.{Event as TestingEvent, Status}

object TimeoutThreadDump {
  val dumpLimitSeconds: Long = 60

  def causes(thrown: Throwable): Seq[String] =
    Iterator
      .iterate(thrown)(_.getCause)
      .takeWhile(_ != null)
      .take(16)
      .map(cause => s"${cause.getClass.getName}: ${cause.getMessage}")
      .toVector

  def timeoutMessage(text: String): Boolean =
    text.contains("java.util.concurrent.TimeoutException") && text.contains("test timed out after")

  def timedOut(event: TestingEvent): Boolean =
    (event.status == Status.Error || event.status == Status.Failure) &&
      event.throwable.isDefined && causes(event.throwable.get).exists(timeoutMessage)

  def javaForks(parent: ProcessHandle): Seq[(Long, Path)] =
    parent
      .descendants()
      .iterator
      .asScala
      .flatMap(process =>
        process.info.command.toScala.map(Path.of(_)).filter(_.getFileName.toString == "java").map(process.pid -> _)
      )
      .toVector

  def jcmd(java: Path): Path = java.resolveSibling("jcmd")

  def threadDump(pid: Long, java: Path): String = {
    val tool = jcmd(java)
    if !Files.isExecutable(tool) then s"no jcmd beside $java: no thread dump of fork $pid"
    else
      Try {
        val output = Files.createTempFile("histmersion-thread-dump", ".txt")
        try {
          val process = new ProcessBuilder(tool.toString, pid.toString, "Thread.print", "-l")
            .redirectErrorStream(true)
            .redirectOutput(output.toFile)
            .start()
          if process.waitFor(dumpLimitSeconds, TimeUnit.SECONDS) then Files.readString(output)
          else {
            process.destroyForcibly()
            s"jcmd did not answer within $dumpLimitSeconds s for fork $pid"
          }
        } finally Files.deleteIfExists(output)
      }.fold(failure => s"no thread dump of fork $pid: $failure", identity)
  }

  final class Listener(log: Logger) extends TestsListener {
    override def doInit(): Unit = ()
    override def startGroup(name: String): Unit = ()
    override def testEvent(event: TestEvent): Unit =
      event.detail.filter(timedOut).foreach { timeout =>
        val forks = javaForks(ProcessHandle.current())
        log.warn(s"${timeout.fullyQualifiedName} timed out: thread dumps of ${forks.size} forked test JVM(s) follow")
        forks.foreach { case (pid, java) =>
          log.warn(s"thread dump of forked test JVM $pid (${timeout.fullyQualifiedName}):\n${threadDump(pid, java)}")
        }
      }
    override def endGroup(name: String, t: Throwable): Unit = ()
    override def endGroup(name: String, result: TestResult): Unit = ()
    override def doComplete(finalResult: TestResult): Unit = ()
  }

  val settings: Seq[Setting[?]] = Seq(
    Test / testListeners ++= Def.uncached {
      val forked = (Test / fork).value
      val log = streams.value.log
      if forked then Seq(new Listener(log)) else Seq.empty
    }
  )
}
