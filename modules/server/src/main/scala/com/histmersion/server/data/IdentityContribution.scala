package com.histmersion
package server.data

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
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
import util.identity.{IdentityExchange, Record, Tombstone}
import util.identity.stored.TombstoneLine
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class IdentityContribution(service: IdentityExchange, codec: Bundle.Codec) extends Carried.Planned:
  def owner: Contribution.Owner = IdentityProtocol.contribution.owner
  def entries: Vector[Entry] = IdentityProtocol.contribution.carried
  private def entry: Entry.Name = IdentityProtocol.tombstones.name

  def detached(request: MergePlanner.Request): Either[Problems, PlanRules.Detached] = Right(
    IdentityContribution.Captured
  )
  def materialized(request: MergePlanner.Request, detached: PlanRules.Detached): Either[Problems, PlanRun] =
    detached match
      case IdentityContribution.Captured => IdentityContribution.planned(request, codec)
      case _                             => Left(NonEmptyVector.one(Bundle.Refused.ConcurrentSnapshot))

  def metadata(scope: Bundle.Scope): Either[Problems, Carried.Metadata] =
    service
      .snapshot(scope.since.map(Record.Time.lift.carried(_)))
      .map(state =>
        Carried.Metadata(state.tombstones.map(value => Bundle.Time.lift.carried(value.deleted)).maxOption, None)
      )

  def page(
      name: Entry.Name,
      scope: Bundle.Scope,
      after: Option[Bundle.Cursor],
      size: Bundle.PageSize
  ): Either[Problems, Bundle.Page] =
    if name != entry then Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(name)))
    else
      service.snapshot(scope.since.map(Record.Time.lift.carried(_))).map { state =>
        val rows = state.tombstones
          .map { value =>
            Bundle.Row(
              IdentityContribution.Text.cursor(value.record.toString),
              IdentityContribution.Text.payload(writeToString(TombstoneLine.of(value))),
              Vector.empty
            )
          }
          .filter(row => after.forall(Bundle.Cursor.codepoint.lt(_, row.cursor)))
        val selected = Bundle.PageSize.first(size, rows)
        Bundle.Page(
          selected,
          selected.lastOption.map(_.cursor).filter(_ => selected.size == IdentityContribution.Size.raw(size))
        )
      }

  def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
    if entry.name != this.entry then Left(NonEmptyVector.one(Bundle.Refused.UnexpectedEntry(entry.name)))
    else
      try
        val _ = readFromString[TombstoneLine](IdentityContribution.Text.raw(payload))
        Right(Bundle.References(None, Vector.empty, Vector.empty))
      catch case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))

  def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, Option[A]] =
    val _ = (blob, work)
    Right(None)

object IdentityContribution:
  private case object Captured extends PlanRules.Detached

  def planned(request: MergePlanner.Request, codec: Bundle.Codec): Either[Problems, PlanRun] =
    val definition = IdentityProtocol.tombstones
    request.entries
      .filter(_.name == definition.name)
      .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, entry) =>
        for
          found <- done
          next <-
            try
              val dto = readFromString[TombstoneLine](Text.raw(entry.payload))
              Kind
                .fromRecord(dto.kind)
                .toRight(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, Bundle.File.Lines(1))))
                .map(kind =>
                  Row(
                    dto,
                    BundlePlan.Line(
                      kind,
                      foreign = dto.uid,
                      uid = dto.uid,
                      Text.label(dto.uid),
                      foreignRev = BundlePlan.Rev.deleted,
                      rev = BundlePlan.Rev.deleted,
                      BundlePlan.Presence.Deleted,
                      None,
                      Vector.empty,
                      entry.payload
                    )
                  )
                )
            catch
              case _: JsonReaderException =>
                Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, Bundle.File.Lines(1))))
        yield found :+ next
      }
      .map(rows => Run(rows, codec))

  final private case class Row(value: TombstoneLine, line: BundlePlan.Line)
  final private case class Run(rows: Vector[Row], codec: Bundle.Codec) extends PlanRun:
    def owner: Contribution.Owner = IdentityProtocol.contribution.owner
    def foreign: Vector[BundlePlan.Line] = rows.map(_.line)
    def local: Vector[BundlePlan.Line] = Vector.empty
    def labels: Map[Kind, Set[PlanRelabels.Label]] = Map.empty
    def bodies: Map[Bundle.Digest, Diff3.Text] = Map.empty
    override def tombstones: Vector[Tombstone] = rows.map(_.value.model)
    override def projected: Either[Problems, Vector[PlanMerge.Entry]] = Right(
      rows.map(row => PlanMerge.Entry(IdentityProtocol.tombstones.name, row.line.payload))
    )
    def matches(input: MergePlanner.Input): Vector[SourcePair] = Vector.empty
    def sourceQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def ownedQuestions(context: PairQuestions): Vector[PlanQuestions.Issue] = Vector.empty
    def first(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
      PlanRun.Changed(this, PlanMerge.empty)
    )
    def merged(context: PairQuestions, answers: PlanQuestions.Result): Either[Problems, PlanRun.Changed] = Right(
      PlanRun.Changed(this, PlanMerge.empty)
    )
    def relinked(citekeys: Map[PlanRelabels.Label, PlanRelabels.Label]): Either[Problems, PlanRun] = Right(this)
    def localized(
        mapped: Map[Id[Record], Id[Record]],
        labels: Map[Id[Record], PlanRelabels.Label]
    ): Either[Problems, PlanRun] =
      rows
        .foldLeft[Either[Problems, Vector[Row]]](Right(Vector.empty)) { (done, row) =>
          val uid = mapped.getOrElse(row.value.uid, row.value.uid)
          val next = row.value.modify(_.uid).setTo(uid)
          for
            found <- done
            payload <- codec.stamped(
              IdentityProtocol.tombstones,
              Text.payload(writeToString(next)),
              Bundle.File.Lines(1)
            )
          yield found :+ Row(
            next,
            row.line
              .modify(_.uid)
              .setTo(uid)
              .modify(_.label)
              .setTo(labels.getOrElse(uid, row.line.label))
              .modify(_.payload)
              .setTo(payload)
          )
        }
        .map(next => Run(next, codec))

  private object Text extends Newtype[String, Pure]:
    def label(value: Id[Record]): PlanRelabels.Label = PlanRelabels.Label.lift.carried(carry(value.toString))
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def payload(value: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(value))
    def cursor(value: String): Bundle.Cursor = Bundle.Cursor.lift.carried(carry(value))
  private object Size extends Newtype[Int, Pure]:
    def raw(value: Bundle.PageSize): Int = unwrap(lift.carried(value))
