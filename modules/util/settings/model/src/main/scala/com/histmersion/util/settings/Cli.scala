package com.histmersion.util.settings

import com.histmersion.kernel.{Newtype, Refusal}
import com.histmersion.util.storage.{Key, Root}
import io.github.iltotore.iron.constraint.any.Pure
import io.github.iltotore.iron.constraint.numeric.Positive
import java.time.Duration
import scala.annotation.tailrec

final case class Cli(serverUrl: Cli.ServerUrl, tokenFile: Cli.TokenFile)

object Cli:
  final case class Following(
      timeout: Following.Timeout,
      poll: Following.Poll,
      backoff: Following.Backoff,
      failedPolls: Following.FailedPolls
  )

  object Following:
    type Timeout = Timeout.T
    object Timeout extends Newtype[Long, Positive]:
      extension (timeout: Timeout) def period: Duration = Duration.ofSeconds(unwrap(timeout))

    type Poll = Poll.T
    object Poll extends Newtype[Long, Positive]:
      extension (poll: Poll) def period: Duration = Duration.ofMillis(unwrap(poll))

    type Backoff = Backoff.T
    object Backoff extends Newtype[Long, Positive]:
      extension (backoff: Backoff) def period: Duration = Duration.ofSeconds(unwrap(backoff))

    type FailedPolls = FailedPolls.T
    object FailedPolls extends Newtype[Int, Positive]

    type Failures = Failures.T
    object Failures extends Newtype[Int, Pure]:
      val none: Failures = Failures(0)

      def borne(failedPolls: FailedPolls): Failures = lift.carried(failedPolls)

      extension (failures: Failures)
        def next: Failures = carry(unwrap(failures) + 1)

        def waitAfter(poll: Poll, backoff: Backoff): Duration =
          doubled(remaining = unwrap(failures) - 1, wait = poll.period, ceiling = backoff.period)

      @tailrec private def doubled(remaining: Int, wait: Duration, ceiling: Duration): Duration =
        val capped = if wait.compareTo(ceiling) > 0 then ceiling else wait
        if remaining <= 0 || capped.compareTo(ceiling) >= 0 then capped
        else doubled(remaining = remaining - 1, wait = wait.multipliedBy(2L), ceiling = ceiling)

  type ServerUrl = ServerUrl.T
  object ServerUrl extends Newtype[String, Pure]

  final case class Located(directory: Root, name: Key)

  type TokenFile = TokenFile.T
  object TokenFile extends Newtype[String, Pure]:
    extension (file: TokenFile)
      def located: Option[Either[Refusal[Key], Located]] =
        val path = unwrap(file).trim
        Option.when(path.nonEmpty) {
          val cut = path.lastIndexOf('/')
          val directory = if cut < 0 then "." else if cut == 0 then "/" else path.substring(0, cut)
          Key.lift
            .parsed(carry(path.substring(cut + 1)))
            .map(name => Located(directory = Root.lift.carried(carry(directory)), name = name))
        }
