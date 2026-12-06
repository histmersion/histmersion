package com.histmersion.domain.personal

import com.histmersion.domain.kernel.database.{ReadTx, WriteTx}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.util.identity.{Origin, Reference}
import hearth.kindlings.optics.syntax.*

final case class ReadMark(
    id: Id[ReadMark],
    owner: Personal.Owner,
    item: Target.Item,
    shown: Option[Target.Label],
    read: Option[Personal.Time],
    opened: Option[Personal.Time],
    origin: Id[Origin],
    created: Personal.Time,
    updated: Personal.Time
)

object ReadMark:
  enum Change derives CanEqual:
    case Read, Unread, Opened

  enum Show derives CanEqual:
    case Read, Opened, All

  def shown(marks: Vector[ReadMark], show: Show): Vector[ReadMark] = show match
    case Show.Read   => latest(marks)(_.read)
    case Show.Opened => latest(marks)(_.opened)
    case Show.All    => marks.sorted(using latestFirst)

  private def latest(marks: Vector[ReadMark])(at: ReadMark -> Option[Personal.Time]): Vector[ReadMark] =
    marks
      .flatMap(mark => at(mark).map(time => (time, mark)))
      .sorted(using
        Ordering.by[(Personal.Time, ReadMark), (Personal.Time, Id[ReadMark])]((time, mark) => (time, mark.id)).reverse
      )
      .map((_, mark) => mark)

  enum Problem extends KernelProblem derives CanEqual:
    case Unreadable(kind: Reference.Kind)

    def outcome: Outcome = this match
      case Unreadable(_) => Outcome.Usage

  trait Repository:
    def marks(owner: Personal.Owner)(using ReadTx): Either[Problems, Vector[ReadMark]]
    def find(owner: Personal.Owner, item: Target.Item)(using ReadTx): Either[Problems, Option[ReadMark]]
    def write(mark: ReadMark)(using WriteTx): Either[Problems, ReadMark]

  extension (mark: ReadMark)
    def changed(change: Change, shown: Option[Target.Label], at: Personal.Time): ReadMark =
      val labelled = mark.modify(_.shown).setTo(shown.orElse(mark.shown)).modify(_.updated).setTo(at)
      change match
        case Change.Read   => labelled.modify(_.read).setTo(Some(at))
        case Change.Unread => labelled.modify(_.read).setTo(None)
        case Change.Opened => labelled.modify(_.opened).setTo(Some(at))

  def latestFirst: Ordering[ReadMark] =
    Ordering.by[ReadMark, (Personal.Time, Id[ReadMark])](mark => (mark.updated, mark.id)).reverse
