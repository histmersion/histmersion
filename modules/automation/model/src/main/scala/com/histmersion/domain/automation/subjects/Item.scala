package com.histmersion.domain.automation.subjects

import com.histmersion.kernel.Newtype
import io.github.iltotore.iron.constraint.any.Pure
import java.time.Instant

final case class Item(
    id: Item.Id,
    manager: Item.Manager,
    kind: Item.Kind,
    target: Subject,
    status: Item.Status,
    outcome: Option[Item.Outcome],
    attempts: Item.Attempts,
    run: Option[AgentRun.Id],
    updated: Item.Time
) derives CanEqual

object Item:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]

  type Manager = Manager.T
  object Manager extends Newtype[String, Pure]

  type Kind = Kind.T
  object Kind extends Newtype[String, Pure]

  type Outcome = Outcome.T
  object Outcome extends Newtype[String, Pure]:
    def stated(outcome: Outcome): Option[Outcome] =
      val said = unwrap(outcome).trim.stripPrefix("stopped:").stripPrefix("failed:").trim
      Option.when(said.nonEmpty)(carry(said))

  type Attempts = Attempts.T
  object Attempts extends Newtype[Int, Pure]

  type Time = Time.T
  object Time extends Newtype[Instant, Pure]

  enum Status(val wire: Status.Wire) derives CanEqual:
    case Pending extends Status(Status.Wire("pending"))
    case Held extends Status(Status.Wire("held"))
    case Active extends Status(Status.Wire("active"))
    case Done extends Status(Status.Wire("done"))
    case Stopped extends Status(Status.Wire("stopped"))
    case Failed extends Status(Status.Wire("failed"))
    case Cancelled extends Status(Status.Wire("cancelled"))

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Status] = values.find(_.wire == wire)

  def byTarget(items: Vector[Item]): Map[Subject, Item] = items.map(item => item.target -> item).toMap
