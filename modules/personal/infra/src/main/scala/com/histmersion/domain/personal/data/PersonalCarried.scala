package com.histmersion
package domain.personal.data

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.personal.{Bookmark, Note, PersonalExchange, ReadMark, Target}
import domain.personal.stored.exchange.{BookmarkLine, NoteLine, ReadMarkLine}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundlePlan,
  Carried,
  Diff3,
  Entry,
  Kind,
  MergePlanner,
  PairQuestions,
  PlanMerge,
  PlanQuestions,
  PlanRelabels,
  PlanRules,
  PlanRun,
  SourcePair
}
import util.data.registry.Contribution
import util.database.SharedTransactor
import util.identity.Record
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class PersonalCarried(reader: PersonalCarried.Reader, exchange: PersonalExchange) extends Carried.Planned:
  def owner: Contribution.Owner = PersonalProtocol.contribution.owner
  def entries: Vector[Entry] = PersonalProtocol.contribution.carried

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = Right(PersonalCarried.Captured)

  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case PersonalCarried.Captured =>
        request.entries
          .filter(entry => entries.exists(_.name == entry.name))
          .foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, entry) =>
            for
              found <- done
              _ <- PersonalCarried.decoded(entry.name, entry.payload, Bundle.File.Lines(1))
            yield found :+ entry
          }
          .map(PersonalCarried.Run(_, Map.empty))
      case _ => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    reader.snapshot(PersonalCarried.held(exchange, scope)).map { rows =>
      val times = rows.notes.map(PersonalExchange.changed(_)(_.updated)) ++
        rows.bookmarks.map(PersonalExchange.changed(_)(_.updated)) ++ rows.marks.map(_.updated)
      Carried.Metadata(times.map(Bundle.Time.lift.carried(_)).maxOption, None)
    }

  def page(
      entry: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    reader.snapshot(PersonalCarried.held(exchange, scope)).flatMap { rows =>
      val written =
        if entry == PersonalProtocol.notes then
          Right(rows.notes.map(value => PersonalCarried.row(value.value.id, writeToString(NoteLine.of(value)))))
        else if entry == PersonalProtocol.bookmarks then
          Right(
            rows.bookmarks.map(value => PersonalCarried.row(value.value.id, writeToString(BookmarkLine.of(value))))
          )
        else if entry == PersonalProtocol.marks then
          Right(rows.marks.map(value => PersonalCarried.row(value.id, writeToString(ReadMarkLine.of(value)))))
        else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry)))
      written.map { all =>
        val selected =
          Bundle.PageSize.first(size, all.filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor))))
        Bundle.Page(
          selected,
          selected.lastOption.map(_.cursor).filter(_ => selected.size == PersonalCarried.Size.raw(size))
        )
      }
    }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    PersonalCarried.decoded(entry.name, payload, line).map(_ => Bundle.References(None, Vector.empty, Vector.empty))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

object PersonalCarried:
  private case object Captured extends PlanRules.Detached

  trait Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A]

  final class Database(transactor: Transactor, shared: SharedTransactor) extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = shared.readOnly(transactor.read(work))

  final class Memory extends Reader:
    def snapshot[A](work: ReadTx ?=> Either[Problems, A]): Either[Problems, A] = work(using new ReadTx {})

  def held(exchange: PersonalExchange, scope: Bundle.Scope)(using ReadTx): Either[Problems, PersonalExchange.Rows] =
    for
      notes <- exchange.notes(scope)
      bookmarks <- exchange.bookmarks(scope)
      marks <- exchange.marks(scope)
    yield PersonalExchange.Rows(notes, bookmarks, marks)

  def offered(entries: Vector[PlanMerge.Entry]): Either[Problems, PersonalExchange.Rows] =
    entries
      .filter(entry => PersonalProtocol.contribution.carried.exists(_.name == entry.name))
      .foldLeft[Either[Problems, PersonalExchange.Rows]](Right(PersonalExchange.Rows.empty)) { (done, entry) =>
        for
          found <- done
          row <- decoded(entry.name, entry.payload, Bundle.File.Lines(1))
        yield row match
          case Decoded.Noted(value)      => found.modify(_.notes).using(_ :+ value)
          case Decoded.Bookmarked(value) => found.modify(_.bookmarks).using(_ :+ value)
          case Decoded.Marked(value)     => found.modify(_.marks).using(_ :+ value)
      }

  private enum Decoded:
    case Noted(value: PersonalExchange.Kept[Note])
    case Bookmarked(value: PersonalExchange.Kept[Bookmark])
    case Marked(value: ReadMark)

  private def decoded(name: Entry.Name, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Decoded] =
    val invalid = NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, line))
    try
      if name == PersonalProtocol.notes then
        readFromString[NoteLine](Text.raw(payload)).kept.left.map(_ => invalid).map(Decoded.Noted(_))
      else if name == PersonalProtocol.bookmarks then
        readFromString[BookmarkLine](Text.raw(payload)).kept.left.map(_ => invalid).map(Decoded.Bookmarked(_))
      else if name == PersonalProtocol.marks then
        readFromString[ReadMarkLine](Text.raw(payload)).mark.left.map(_ => invalid).map(Decoded.Marked(_))
      else Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(name)))
    catch case _: JsonReaderException => Left(invalid)

  private def row[A](id: Id[A], payload: String): Bundle.Row =
    Bundle.Row(Text.cursor(id.toString), Text.payload(payload), Vector.empty)

  final private case class Run(passed: Vector[PlanMerge.Entry], known: Map[Id[Record], Target.Key]) extends PlanRun:
    def owner: Contribution.Owner = PersonalProtocol.contribution.owner
    def foreign: Vector[BundlePlan.Line] = Vector.empty
    def local: Vector[BundlePlan.Line] = Vector.empty
    def labels: Map[Kind, Set[PlanRelabels.Label]] = Map.empty
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    override def projected: Either[Problems, Vector[PlanMerge.Entry]] = Right(passed)
    def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
      PlanRun.Changed(this, PlanMerge.empty)
    )
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
      PlanRun.Changed(this, PlanMerge.empty)
    )
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] =
      val keys = citekeys.map((from, to) => Target.Key.lift.carried(from) -> Target.Key.lift.carried(to))
      moved(passed)(PersonalExchange.Rows.relinked(_, keys)).map(Run(_, known))
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] =
      val keys = known ++ labels.map((uid, label) => uid -> Target.Key.lift.carried(label))
      moved(passed)(PersonalExchange.Rows.localized(_, mapped, keys)).map(Run(_, keys))

  private def moved(entries: Vector[PlanMerge.Entry])(
      change: PersonalExchange.Rows => PersonalExchange.Rows
  ): Either[Problems, Vector[PlanMerge.Entry]] =
    entries.foldLeft[Either[Problems, Vector[PlanMerge.Entry]]](Right(Vector.empty)) { (done, entry) =>
      for
        found <- done
        row <- decoded(entry.name, entry.payload, Bundle.File.Lines(1))
      yield
        val before = row match
          case Decoded.Noted(value)      => PersonalExchange.Rows(Vector(value), Vector.empty, Vector.empty)
          case Decoded.Bookmarked(value) => PersonalExchange.Rows(Vector.empty, Vector(value), Vector.empty)
          case Decoded.Marked(value)     => PersonalExchange.Rows(Vector.empty, Vector.empty, Vector(value))
        val after = change(before)
        if PersonalExchange.Rows.targets(after) == PersonalExchange.Rows.targets(before) then found :+ entry
        else
          val written = after.notes.map(value => writeToString(NoteLine.of(value))) ++
            after.bookmarks.map(value => writeToString(BookmarkLine.of(value))) ++
            after.marks.map(value => writeToString(ReadMarkLine.of(value)))
          found ++ written.map(text => PlanMerge.Entry(entry.name, Text.payload(text)))
    }

  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))

  private object Size extends Newtype[Int, Pure]:
    def raw(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
