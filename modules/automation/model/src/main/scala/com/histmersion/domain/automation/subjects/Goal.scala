package com.histmersion
package domain.automation.subjects

import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

import scala.annotation.tailrec

final case class Goal(slug: Goal.Slug, title: Goal.Title, status: Goal.Status) derives CanEqual

object Goal:
  type Slug = Slug.T
  object Slug extends Newtype[String, Pure]:
    def stated(slug: Slug): Option[Slug] = Option(unwrap(slug).trim).filter(_.nonEmpty).map(carry)

    def named(slug: Slug): Option[Slug] = stated(slug).filter(trimmed => unwrap(trimmed).matches(rule))

    private def rule: String = "[a-z0-9][a-z0-9_.-]{0,120}"

    def listed: Ordering[Slug] = Ordering.fromLessThan((one, other) => before(one = unwrap(one), other = unwrap(other)))

    private def before(one: String, other: String): Boolean =
      @tailrec
      def from(at: Int): Boolean =
        if at >= one.length || at >= other.length then one.length - at < other.length - at
        else if one.charAt(at) == other.charAt(at) then from(at + 1)
        else one.codePointAt(at) < other.codePointAt(at)
      from(0)

  type Title = Title.T
  object Title extends Newtype[String, Pure]

  enum Status(val wire: Status.Wire) derives CanEqual:
    case Planned extends Status(Status.Wire("planned"))
    case Seeding extends Status(Status.Wire("seeding"))
    case Compiled extends Status(Status.Wire("compiled"))
    case Reviewed extends Status(Status.Wire("reviewed"))
    case Done extends Status(Status.Wire("done"))

  object Status:
    type Wire = Wire.T
    object Wire extends Newtype[String, Pure]

    def read(wire: Wire): Option[Status] = values.find(_.wire == wire)

  final case class Link(goal: Slug, kind: Link.Kind, ref: Subject) derives CanEqual

  object Link:
    def listed: Ordering[Link] = Ordering.by((link: Link) =>
      (Slug.lift.carried(link.kind.wire), Slug.lift.carried(link.ref))
    )(using Ordering.Tuple2(using Slug.listed, Slug.listed))
    enum Kind(val wire: Kind.Wire) derives CanEqual:
      case Source extends Kind(Kind.Wire("source"))
      case Article extends Kind(Kind.Wire("article"))
      case Query extends Kind(Kind.Wire("query"))
      case QueueItem extends Kind(Kind.Wire("queue-item"))

    object Kind:
      def read(wire: Wire): Option[Kind] = values.find(_.wire == wire)
      type Wire = Wire.T
      object Wire extends Newtype[String, Pure]

  final case class Linked(ref: Subject, goal: Goal) derives CanEqual

  def linked(rows: Vector[Linked]): Map[Subject, Vector[Goal]] =
    rows.distinct
      .sortBy(_.goal.slug)(using Slug.listed)
      .groupMap(_.ref)(_.goal)
