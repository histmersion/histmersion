package com.histmersion
package util.data.exchange

import domain.kernel.database.{ReadTx, Transactor}
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.backup.Backup
import util.database.SharedState
import util.identity.{Alias, Record}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.{Not, Pure}
import io.github.iltotore.iron.constraint.numeric.Positive
import io.github.iltotore.iron.constraint.string.Blank

import java.util.Locale

import scala.caps.SharedCapability

trait History extends SharedCapability:
  def list(limit: Bundle.PageSize)(using Granted.SettingsRead): Either[Problems, Vector[History.Info]]
  def show(prefix: Id.Prefix)(using Granted.SettingsRead): Either[Problems, History.Detail]
  def ledger(query: History.Query)(using Granted.SettingsRead): Either[Problems, History.Ledger]

object History:
  final case class Settings(listLimit: Bundle.PageSize, ledgerLimit: Bundle.PageSize, queueLabelChars: Characters)
      derives CanEqual
  type Characters = Characters.T
  object Characters extends Newtype[Int, Positive]:
    def first[A](size: Characters, values: Vector[A]): Vector[A] = values.take(unwrap(size))

  final case class Header(
      id: Id[Merge],
      bundleId: Id[Bundle],
      bundleSha256: Bundle.Digest,
      from: Bundle.Instance,
      appliedAt: Bundle.Time,
      planHash: Option[MergePlanner.Hash],
      backup: Option[Backup.File]
  ) derives CanEqual

  object Header:
    def newest: Ordering[Header] = Ordering.fromLessThan { (left, right) =>
      if left.appliedAt == right.appliedAt then right.id.precedes(left.id)
      else summon[Ordering[Bundle.Time]].gt(left.appliedAt, right.appliedAt)
    }

  final case class Merge(header: Header, report: Report, resolutions: Option[Resolution]) derives CanEqual
  final case class Listing(header: Header, ledgerRows: Report.Count) derives CanEqual
  final case class Info(header: Header, ledgerRows: Report.Count, redirects: Report.Count) derives CanEqual
  final case class Detail(
      merge: Info,
      report: Report,
      resolutions: Option[Resolution],
      remembered: Vector[PlanQuestions.Answer]
  ) derives CanEqual
  final case class Remembered(merge: Id[Merge], choice: PlanQuestions.Choice) derives CanEqual

  final case class Entry(
      foreignUid: Id[Record],
      kind: Kind,
      mergeId: Id[Merge],
      foreignRev: BundlePlan.Rev,
      localUid: Id[Record],
      localRevAfter: Option[BundlePlan.Rev],
      decision: BundlePlan.Decision,
      recordedAt: Bundle.Time
  ) derives CanEqual

  object Entry:
    def recent: Ordering[Entry] = Ordering.fromLessThan { (left, right) =>
      if left.recordedAt == right.recordedAt then left.foreignUid.precedes(right.foreignUid)
      else summon[Ordering[Bundle.Time]].gt(left.recordedAt, right.recordedAt)
    }
    def grouped: Ordering[Entry] = Ordering.fromLessThan { (left, right) =>
      if left.kind == right.kind then left.foreignUid.precedes(right.foreignUid)
      else
        Bundle.Cursor.codepoint
          .lt(Bundle.Cursor.lift.carried(left.kind.record), Bundle.Cursor.lift.carried(right.kind.record))
    }

  final case class Labeled(entry: Entry, label: Option[PlanRelabels.Label]) derives CanEqual
  final case class Key(kind: Kind, uid: Id[Record]) derives CanEqual
  final case class Ledger(query: Option[Reference], entries: Vector[Labeled], redirects: Vector[Alias]) derives CanEqual

  type Reference = Reference.T
  object Reference extends Newtype[String, Not[Blank]]:
    def read(value: PlanQuestions.Text): Either[Problems, Reference] =
      refine(Text.trimmed(value)).left.map(_ => NonEmptyVector.one(Refused.BlankReference))
    def prefix(value: Reference): Either[Problems, Id.Prefix] =
      Id.Prefix.lift
        .parsed(PlanQuestions.Text.read(unwrap(value).toLowerCase(Locale.ROOT)))
        .left
        .map(_ => NonEmptyVector.one(Refused.InvalidId(value)))

    private object Text extends Newtype[String, Pure]:
      private[Reference] def trimmed(value: PlanQuestions.Text): String = unwrap(lift.carried(value)).trim

  final case class Query(uid: Option[Reference], merge: Option[Query.Merge], limit: Bundle.PageSize) derives CanEqual
  object Query:
    final case class Merge private (reference: Reference, prefix: Id.Prefix) derives CanEqual
    object Merge:
      def of(reference: Reference): Either[Problems, Merge] =
        Reference.prefix(reference).map(prefix => Merge(reference, prefix))
  enum Filter derives CanEqual:
    case Recent
    case Merge(id: Id[History.Merge])
    case Uid(id: Id[Record], aliases: Set[Id[Record]])

  trait Labels extends SharedCapability:
    def target(reference: Reference): Either[Problems, Option[Id[Record]]]
    def names(records: Set[Key]): Either[Problems, Map[Key, PlanRelabels.Label]]
    def redirects(record: Id[Record]): Either[Problems, Vector[Alias]]
    def counts(merges: Set[Id[Merge]]): Either[Problems, Map[Id[Merge], Report.Count]]

  trait Repository:
    def list(limit: Bundle.PageSize)(using ReadTx): Either[Problems, Vector[Listing]]
    def find(prefix: Id.Prefix)(using ReadTx): Either[Problems, Vector[Listing]]
    def detail(id: Id[Merge])(using
        ReadTx
    ): Either[Problems, Option[(Report, Option[Resolution], Vector[PlanQuestions.Answer])]]
    def ledger(filter: Filter, limit: Bundle.PageSize)(using ReadTx): Either[Problems, Vector[Entry]]

  def apply(transactor: Transactor, repository: Repository, labels: Labels): History =
    Implementation(transactor, repository, labels)

  private def unique(rows: Vector[Listing], prefix: Id.Prefix): Either[Problems, Listing] = rows match
    case Vector(row) => Right(row)
    case Vector()    => Left(NonEmptyVector.one(Refused.Missing(prefix)))
    case _           => Left(NonEmptyVector.one(Refused.Ambiguous(prefix)))

  private def complete(rows: Vector[Listing], labels: Labels): Either[Problems, Vector[Info]] =
    labels.counts(rows.map(_.header.id).toSet).map { counts =>
      rows.map(row =>
        Info(row.header, ledgerRows = row.ledgerRows, redirects = counts.getOrElse(row.header.id, Report.Count(0)))
      )
    }

  private def complete(row: Listing, labels: Labels): Either[Problems, Info] =
    labels
      .counts(Set(row.header.id))
      .map(counts =>
        Info(row.header, ledgerRows = row.ledgerRows, redirects = counts.getOrElse(row.header.id, Report.Count(0)))
      )

  private def target(reference: Option[Reference], labels: Labels): Either[Problems, Option[Id[Record]]] =
    reference match
      case None        => Right(None)
      case Some(value) =>
        labels.target(value).flatMap(_.toRight(NonEmptyVector.one(Refused.RecordMissing(value)))).map(Some(_))

  private def filter(uid: Option[Id[Record]], merge: Option[Id[Merge]], redirects: Vector[Alias]): Filter =
    (uid, merge) match
      case (Some(id), _)    => Filter.Uid(id, redirects.filter(_.current == id).map(_.retired).toSet)
      case (None, Some(id)) => Filter.Merge(id)
      case (None, None)     => Filter.Recent

  private def labeled(
      query: Query,
      rows: Vector[Entry],
      redirects: Vector[Alias],
      labels: Labels
  ): Either[Problems, Ledger] =
    labels.names(rows.map(row => Key(row.kind, row.localUid)).toSet).map { names =>
      Ledger(
        query.uid.orElse(query.merge.map(_.reference)),
        rows.map(row => Labeled(row, names.get(Key(row.kind, row.localUid)))),
        redirects
      )
    }

  final private class Implementation(transactor: Transactor, repository: Repository, labels: Labels) extends History:
    def list(limit: Bundle.PageSize)(using Granted.SettingsRead): Either[Problems, Vector[Info]] =
      transactor.read(repository.list(limit).flatMap(rows => complete(rows, labels)))

    def show(prefix: Id.Prefix)(using Granted.SettingsRead): Either[Problems, Detail] = transactor.read {
      for
        matches <- repository.find(prefix)
        row <- unique(matches, prefix)
        info <- complete(row, labels)
        detail <- repository.detail(row.header.id)
        found <- detail.toRight(NonEmptyVector.one(Refused.MissingDetail(row.header.id)))
      yield Detail(info, found._1, found._2, found._3)
    }

    def ledger(query: Query)(using Granted.SettingsRead): Either[Problems, Ledger] = transactor.read {
      for
        uid <- target(query.uid, labels)
        merge <- query.merge match
          case None           => Right(None)
          case Some(selected) =>
            repository
              .find(selected.prefix)
              .flatMap(rows => unique(rows, selected.prefix))
              .map(row => Some(row.header.id))
        redirects <- uid.fold[Either[Problems, Vector[Alias]]](Right(Vector.empty))(labels.redirects)
        rows <- repository.ledger(filter(uid, merge, redirects), query.limit)
        result <- labeled(query, rows, redirects, labels)
      yield result
    }

  final case class State private (
      merges: Vector[Merge],
      decisions: Map[PlanQuestions.Id, Remembered],
      entries: Vector[Entry]
  ) derives CanEqual:
    def listed(limit: Bundle.PageSize): Vector[Listing] = Bundle.PageSize.first(
      limit,
      merges.sortBy(_.header)(using Header.newest).map { merge =>
        Listing(merge.header, Report.Count.of(entries.count(_.mergeId == merge.header.id)))
      }
    )
    def matching(prefix: Id.Prefix): Vector[Listing] = merges
      .filter(merge => Id.hasPrefix(merge.header.id, prefix))
      .sortBy(_.header)(using Header.newest)
      .take(2)
      .map(merge => Listing(merge.header, Report.Count.of(entries.count(_.mergeId == merge.header.id))))
    def detail(id: Id[Merge]): Option[(Report, Option[Resolution], Vector[PlanQuestions.Answer])] =
      merges.find(_.header.id == id).map { merge =>
        val remembered = decisions.toVector
          .filter(_._2.merge == id)
          .sortBy((issue, _) => Bundle.Cursor.lift.carried(issue))(using Bundle.Cursor.codepoint)
          .map((issue, value) => PlanQuestions.Answer(issue, value.choice, None))
        (merge.report, merge.resolutions, remembered)
      }
    def ledger(filter: Filter, limit: Bundle.PageSize): Vector[Entry] =
      val selected = filter match
        case Filter.Recent    => entries.sorted(using Entry.recent)
        case Filter.Merge(id) =>
          entries.filter(_.mergeId == id).sorted(using Entry.grouped)
        case Filter.Uid(id, aliases) =>
          entries
            .filter(row => row.foreignUid == id || row.localUid == id || aliases(row.foreignUid))
            .sorted(using Entry.recent)
      Bundle.PageSize.first(limit, selected)

  object State:
    def empty: State = State(Vector.empty, Map.empty, Vector.empty)
    def of(
        merges: Vector[Merge],
        decisions: Map[PlanQuestions.Id, Remembered],
        entries: Vector[Entry]
    ): Either[Problems, State] =
      val ids = merges.map(_.header.id)
      val records = entries.map(_.foreignUid)
      val bad = ids.distinct.size != ids.size || records.distinct.size != records.size ||
        decisions.values.exists(value => !ids.contains(value.merge)) || entries.exists(row =>
          !ids.contains(row.mergeId)
        ) ||
        merges.exists(merge =>
          merge.header.bundleId != merge.report.bundleId || merge.header.from.id != merge.report.from.id
        )
      if bad then Left(NonEmptyVector.one(Refused.InvalidState)) else Right(State(merges, decisions, entries))

  final class InMemory(state: SharedState[State], labels: Labels) extends History:
    def list(limit: Bundle.PageSize)(using Granted.SettingsRead): Either[Problems, Vector[Info]] =
      state.readOnly(complete(state.get().listed(limit), labels))
    def show(prefix: Id.Prefix)(using Granted.SettingsRead): Either[Problems, Detail] = state.readOnly {
      for
        row <- unique(state.get().matching(prefix), prefix)
        info <- complete(row, labels)
        detail <- state.get().detail(row.header.id).toRight(NonEmptyVector.one(Refused.MissingDetail(row.header.id)))
      yield Detail(info, detail._1, detail._2, detail._3)
    }
    def ledger(query: Query)(using Granted.SettingsRead): Either[Problems, Ledger] = state.readOnly {
      for
        uid <- target(query.uid, labels)
        merge <- query.merge match
          case None           => Right(None)
          case Some(selected) =>
            unique(state.get().matching(selected.prefix), selected.prefix).map(row => Some(row.header.id))
        redirects <- uid.fold[Either[Problems, Vector[Alias]]](Right(Vector.empty))(labels.redirects)
        rows = state.get().ledger(filter(uid, merge, redirects), query.limit)
        result <- labeled(query, rows, redirects, labels)
      yield result
    }

  enum Refused extends Problem derives CanEqual:
    case BlankReference
    case InvalidLimit
    case InvalidId(value: Reference)
    case Missing(prefix: Id.Prefix)
    case Ambiguous(prefix: Id.Prefix)
    case RecordMissing(value: Reference)
    case MissingDetail(id: Id[Merge])
    case InvalidState
    def outcome: Outcome = this match
      case BlankReference | InvalidLimit | InvalidId(_) | Ambiguous(_) => Outcome.Usage
      case Missing(_) | RecordMissing(_)                               => Outcome.NotFound
      case MissingDetail(_) | InvalidState                             => Outcome.Fault
