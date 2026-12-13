package com.histmersion
package util.log

import kernel.Newtype
import util.log.LogService.Event
import util.storage.Root

import io.github.iltotore.iron.constraint.any.Pure

import java.time.Duration

final case class Recording(
    dir: Root,
    retention: Retention,
    queue: Recording.Queue,
    batch: Recording.Batch,
    flush: Recording.Flush,
    backlog: Recording.Backlog,
    pruneEvery: Retention.Minutes,
    counted: Recording.Counted
) derives CanEqual:
  def treatment(method: Event.Method, path: Recording.Path): Recording.Treatment =
    method.reading match
      case Event.Reading.Reads if counted.covers(path) => Recording.Treatment.Counted
      case Event.Reading.Reads                         => Recording.Treatment.Recorded
      case Event.Reading.Writes                        => Recording.Treatment.Recorded

object Recording:
  enum Treatment derives CanEqual:
    case Counted, Recorded

  type Queue = Queue.T
  object Queue extends Newtype[Int, Pure]:
    private[log] def capacity(queue: Queue): Int = unwrap(queue).max(1)

  type Batch = Batch.T
  object Batch extends Newtype[Int, Pure]:
    private[log] def rows(batch: Batch): Int = unwrap(batch).max(1)

    extension (batch: Batch) def limit: Query.Limit = Query.Limit.of(rows(batch))

  type Flush = Flush.T
  object Flush extends Newtype[Int, Pure]:
    extension (flush: Flush) def period: Duration = Duration.ofMillis(unwrap(flush).max(1).toLong)

  type Backlog = Backlog.T
  object Backlog extends Newtype[Int, Pure]:
    extension (backlog: Backlog)
      def kept[A](pending: Vector[A]): (Vector[A], Vector[A]) =
        val keep = unwrap(backlog).max(0)
        (pending.takeRight(keep), pending.dropRight(keep))

  type Path = Path.T
  object Path extends Newtype[String, Pure]:
    private[log] def textOf(path: Path): String = unwrap(path)

  type Counted = Counted.T
  object Counted extends Newtype[String, Pure]:
    extension (counted: Counted)
      private[Recording] def covers(path: Path): Boolean =
        val asked = Path.textOf(path)
        unwrap(counted)
          .split(",")
          .iterator
          .map(_.trim)
          .filter(_.nonEmpty)
          .exists(named => asked == named.stripSuffix("/") || (named.endsWith("/") && asked.startsWith(named)))
