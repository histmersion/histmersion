package com.histmersion
package domain

import com.histmersion.config.*
import com.histmersion.api.given
import com.histmersion.config.given

import scala.concurrent.{Await, Future, Promise, TimeoutException}
import scala.concurrent.duration.Duration

trait Bounded extends munit.FunSuite:
  override val munitTimeout: Duration = Duration(5, "min")

  override def munitTestTransforms: List[TestTransform] =
    super.munitTestTransforms :+ new TestTransform(
      "bounded",
      t =>
        t.withBody { () =>
          val started = Promise[Future[Any]]()
          val thread = Thread
            .ofPlatform()
            .daemon(true)
            .name(s"test: ${t.name}")
            .start { () =>
              val _ = started.complete(scala.util.Try(t.body()))
            }
          scala.util.Try(Await.result(started.future, munitTimeout)) match
            case scala.util.Success(f)                   => f
            case scala.util.Failure(_: TimeoutException) =>
              thread.interrupt()
              Future.failed(new TimeoutException(s"${t.name}: did not finish within $munitTimeout"))
            case scala.util.Failure(e) => Future.failed(e)
        }
    )
