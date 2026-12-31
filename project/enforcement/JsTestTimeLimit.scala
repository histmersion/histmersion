package histmersion.enforcement

import java.util.concurrent.{Executors, ScheduledExecutorService, ThreadFactory, TimeoutException, TimeUnit}

import scala.concurrent.duration.*
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.Try

import org.scalajs.jsenv.{Input, JSComRun, JSEnv, JSRun, RunConfig}
import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.jsEnv
import sbt.*

object JsTestTimeLimit {
  val limit: SettingKey[FiniteDuration] =
    settingKey[FiniteDuration]("how long one Scala.js test run may take before it is stopped and fails")

  val defaultLimit: FiniteDuration = 10.minutes

  def exceeded(limit: FiniteDuration): TimeoutException =
    new TimeoutException(
      s"the Scala.js test run did not finish within $limit and was stopped: a suite may have thrown while being " +
        "constructed, or a test never completes"
    )

  private val timer: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(new ThreadFactory {
    override def newThread(task: Runnable): Thread = {
      val thread = new Thread(task, "histmersion-js-test-time-limit")
      thread.setDaemon(true)
      thread
    }
  })

  def bounded(run: JSRun, limit: FiniteDuration): Future[Unit] = {
    val outcome = Promise[Unit]()
    val expire: Runnable = () => if outcome.tryFailure(exceeded(limit)) then Try(run.close()).getOrElse(())
    val stop = timer.schedule(expire, limit.toMillis, TimeUnit.MILLISECONDS)
    run.future.onComplete { finished =>
      stop.cancel(false)
      outcome.tryComplete(finished)
    }(using ExecutionContext.parasitic)
    outcome.future
  }

  final class Limited(underlying: JSEnv, limit: FiniteDuration) extends JSEnv {
    override val name: String = s"${underlying.name}, at most $limit"

    override def start(input: Seq[Input], config: RunConfig): JSRun = {
      val run = underlying.start(input, config)
      val finished = bounded(run, limit)
      new JSRun {
        override def future: Future[Unit] = finished
        override def close(): Unit = run.close()
      }
    }

    override def startWithCom(input: Seq[Input], config: RunConfig, onMessage: String => Unit): JSComRun = {
      val run = underlying.startWithCom(input, config, onMessage)
      val finished = bounded(run, limit)
      new JSComRun {
        override def future: Future[Unit] = finished
        override def close(): Unit = run.close()
        override def send(message: String): Unit = run.send(message)
      }
    }
  }

  val settings: Seq[Setting[?]] = Seq(
    Test / limit := defaultLimit,
    Test / jsEnv := Def.uncached(new Limited((Test / jsEnv).value, (Test / limit).value))
  )
}
