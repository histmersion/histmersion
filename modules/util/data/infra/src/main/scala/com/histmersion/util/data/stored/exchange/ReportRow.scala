package com.histmersion
package util.data.stored.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.Strict.given
import util.data.backup.Backup
import util.data.exchange.{Bundle, Diff3, History, Kind, MergePlanner, PlanMerge, PlanQuestions, PlanRelabels, Report}
import util.database.{DatabaseProblem, Schema}
import util.identity.{Origin, Record}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.jsoniterjson.Json as JsonValue
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

import scala.util.Try

final private[data] case class ReportRow(
    bundleId: Id[Bundle],
    from: ReportRow.Instance,
    applied: Boolean,
    counts: Vector[ReportRow.Counts],
    problems: Vector[ReportRow.Notice],
    notes: Vector[PlanQuestions.Text],
    mergeId: Option[Id[History.Merge]],
    issues: Option[Vector[ReportRow.Question]],
    dryRun: Option[Boolean],
    blobs: Option[Report.Count],
    conflicts: Option[Vector[PlanQuestions.Text]],
    planHash: Option[MergePlanner.Hash],
    backup: Option[Backup.File],
    tally: Option[ReportRow.Tally],
    reviews: Option[Vector[PlanQuestions.Text]],
    logEntry: Option[Report.LogEntry],
    replanChanges: Option[Report.Count]
) derives KindlingsJsonValueCodec:
  def model: Either[Problems, Report] =
    val mode = tally match
      case Some(value) =>
        for
          hash <- planHash.toRight(ReportRow.invalid)
          _ <- Either.cond(dryRun.isEmpty && blobs.isEmpty && conflicts.isEmpty, (), ReportRow.invalid)
        yield Report.Mode.Applied(hash, backup, value.model, reviews, logEntry, replanChanges)
      case None =>
        for
          preview <- dryRun.toRight(ReportRow.invalid)
          amount <- blobs.toRight(ReportRow.invalid)
          found <- conflicts.toRight(ReportRow.invalid)
          _ <- Either.cond(
            backup.isEmpty && reviews.isEmpty && logEntry.isEmpty && replanChanges.isEmpty,
            (),
            ReportRow.invalid
          )
        yield Report.Mode.Imported(
          if preview then Report.Preview.Preview else Report.Preview.Apply,
          amount,
          found,
          planHash
        )
    for
      selected <- mode
      quantities <- ReportRow.sequence(counts.map(_.model))
      questions <- issues match
        case None         => Right(None)
        case Some(values) => ReportRow.sequence(values.map(_.model)).map(Some(_))
    yield this
      .into[Report]
      .withFieldComputed(_.from, _.from.transformInto[Bundle.Instance])
      .withFieldComputed(_.applied, value => if value.applied then Report.Status.Applied else Report.Status.Skipped)
      .withFieldConst(_.counts, quantities)
      .withFieldComputed(_.problems, _.problems.map(_.model))
      .withFieldConst(_.issues, questions)
      .withFieldConst(_.mode, selected)
      .transform

private[data] object ReportRow:
  def applied(value: Report): Either[Problems, ReportRow] = value.mode match
    case Report.Mode.Applied(hash, backup, tally, reviews, log, changes) =>
      if value.problems.nonEmpty then Left(invalid)
      else
        Right(
          ReportRow(
            value.bundleId,
            value.from.transformInto[Instance],
            value.applied == Report.Status.Applied,
            value.counts.map(row => row.into[Counts].withFieldComputed(_.kind, _.kind.record).transform),
            Vector.empty,
            value.notes,
            value.mergeId,
            value.issues.map(_.map(question)),
            dryRun = None,
            blobs = None,
            conflicts = None,
            Some(hash),
            backup,
            Some(Tally.of(tally)),
            reviews = reviews,
            log,
            replanChanges = changes
          )
        )
    case Report.Mode.Imported(_, _, _, _) => Left(invalid)

  def imported(value: Report): Either[Problems, ReportRow] = value.mode match
    case Report.Mode.Imported(preview, blobs, conflicts, hash) =>
      if value.problems.nonEmpty then Left(invalid)
      else
        Right(
          ReportRow(
            value.bundleId,
            value.from.transformInto[Instance],
            value.applied == Report.Status.Applied,
            value.counts.map(row => row.into[Counts].withFieldComputed(_.kind, _.kind.record).transform),
            Vector.empty,
            value.notes,
            value.mergeId,
            value.issues.map(_.map(question)),
            Some(preview == Report.Preview.Preview),
            blobs = Some(blobs),
            conflicts = Some(conflicts),
            hash,
            None,
            None,
            reviews = None,
            logEntry = None,
            replanChanges = None
          )
        )
    case Report.Mode.Applied(_, _, _, _, _, _) => Left(invalid)

  private def question(value: Report.Question): Question = value
    .into[Question]
    .withFieldComputed(_.kind, _.kind.wire)
    .withFieldComputed(
      _.severity,
      _.severity match
        case PlanQuestions.Severity.Blocking => PlanQuestions.Text("blocking")
        case PlanQuestions.Severity.Default  => PlanQuestions.Text("default")
        case PlanQuestions.Severity.Info     => PlanQuestions.Text("info")
    )
    .withFieldComputed(_.entity, _.entity.record)
    .withFieldComputed(_.left, _.left.map(_.transformInto[Side]))
    .withFieldComputed(_.right, _.right.map(_.transformInto[Side]))
    .withFieldRenamed(_.rationale, _.why)
    .withFieldComputed(_.options, _.options.map(_.wire))
    .withFieldComputed(_.suggested, _.suggested.map(_.wire))
    .withFieldComputed(_.condition, _.condition.map(row => Condition(row.issue, row.when.wire)))
    .withFieldComputed(_.decision, _.decision.map(_.choice.wire))
    .withFieldComputed(
      _.decidedBy,
      _.decision.map(_.by match
        case PlanQuestions.DecidedBy.Resolution => PlanQuestions.Text("resolution")
        case PlanQuestions.DecidedBy.Policy     => PlanQuestions.Text("policy")
        case PlanQuestions.DecidedBy.Default    => PlanQuestions.Text("default")
        case PlanQuestions.DecidedBy.Remembered => PlanQuestions.Text("remembered"))
    )
    .withFieldComputed(_.detail, _.detail.map(detail))
    .transform

  private def detail(value: PlanQuestions.Detail): Detail = value
    .into[Detail]
    .withFieldComputed(_.fields, _.fields.map(row => Field(row.name, left = row.left, right = row.right)))
    .withFieldComputed(
      _.text,
      _.text.map(row =>
        Comparison(
          row.base,
          left = row.left,
          right = row.right,
          row.result.hunks.map {
            case Diff3.Hunk.Agreed(lines) => Hunk(conflict = false, Vector.empty, left = lines, Vector.empty)
            case Diff3.Hunk.Conflict(base, left, right) =>
              Hunk(conflict = true, base = base, left = left, right = right)
          }
        )
      )
    )
    .withFieldComputed(
      _.place,
      _.place.map(row =>
        Place(
          leftGeometry = row.leftGeometry.map(PlanQuestions.Text.lift.carried(_)),
          rightGeometry = row.rightGeometry.map(PlanQuestions.Text.lift.carried(_)),
          leftSpan = row.leftSpan.map(_.transformInto[Span]),
          rightSpan = row.rightSpan.map(_.transformInto[Span])
        )
      )
    )
    .transform

  private def invalid: Problems =
    NonEmptyVector.one(DatabaseProblem.Unreadable(Schema.Table("merges"), Schema.Column("report")))
  private def sequence[A](values: Vector[Either[Problems, A]]): Either[Problems, Vector[A]] =
    values.foldLeft[Either[Problems, Vector[A]]](Right(Vector.empty))((done, next) =>
      for previous <- done; value <- next yield previous :+ value
    )

  final case class Instance(id: Id[Origin], label: Option[Origin.Label]) derives KindlingsJsonValueCodec
  final case class Counts(
      kind: Record.Kind,
      inserted: Report.Count,
      updated: Report.Count,
      unchanged: Report.Count,
      keptLocal: Report.Count,
      conflicts: Report.Count,
      deleted: Report.Count,
      skippedDeleted: Report.Count,
      held: Report.Count
  ) derives KindlingsJsonValueCodec:
    def model: Either[Problems, Report.Counts] = Kind.fromRecord(kind).toRight(invalid).map { found =>
      this.into[Report.Counts].withFieldConst(_.kind, found).transform
    }

  final case class Notice(
      group: PlanQuestions.Text,
      @named("case") kind: PlanQuestions.Text,
      data: JsonValue,
      text: PlanQuestions.Text
  ) derives KindlingsJsonValueCodec:
    def model: Report.Notice = this
      .into[Report.Notice]
      .withFieldComputed(_.data, value => Bundle.Payload.read(writeToString(value.data)))
      .transform

  final case class Tally(
      sourcesMerged: Report.Count,
      sourcesByScore: Report.Count,
      sourcesRenamed: Report.Count,
      aliases: Report.Count,
      findingsMerged: Report.Count,
      assetsMerged: Report.Count,
      attestationsReanchored: Report.Count,
      attestationsDropped: Report.Count,
      selfLoopsDropped: Report.Count,
      articlesThreeWay: Report.Count,
      articlesFastForward: Report.Count,
      articlesBoth: Report.Count,
      articlesFromFile: Report.Count,
      eventsMerged: Report.Count,
      goalsMerged: Report.Count,
      queueMerged: Report.Count,
      redirects: Report.Count,
      placesMerged: Report.Count,
      periodsMerged: Report.Count
  ) derives KindlingsJsonValueCodec:
    def model: Map[PlanMerge.Count, Report.Count] = Map(
      PlanMerge.Count.SourcesMerged -> sourcesMerged,
      PlanMerge.Count.SourcesByScore -> sourcesByScore,
      PlanMerge.Count.SourcesRenamed -> sourcesRenamed,
      PlanMerge.Count.Aliases -> aliases,
      PlanMerge.Count.FindingsMerged -> findingsMerged,
      PlanMerge.Count.AssetsMerged -> assetsMerged,
      PlanMerge.Count.AttestationsReanchored -> attestationsReanchored,
      PlanMerge.Count.AttestationsDropped -> attestationsDropped,
      PlanMerge.Count.SelfLoopsDropped -> selfLoopsDropped,
      PlanMerge.Count.ArticlesThreeWay -> articlesThreeWay,
      PlanMerge.Count.ArticlesFastForward -> articlesFastForward,
      PlanMerge.Count.ArticlesBoth -> articlesBoth,
      PlanMerge.Count.ArticlesFromFile -> articlesFromFile,
      PlanMerge.Count.EventsMerged -> eventsMerged,
      PlanMerge.Count.GoalsMerged -> goalsMerged,
      PlanMerge.Count.QueueMerged -> queueMerged,
      PlanMerge.Count.Redirects -> redirects,
      PlanMerge.Count.PlacesMerged -> placesMerged,
      PlanMerge.Count.PeriodsMerged -> periodsMerged
    )

  object Tally:
    def of(counts: Map[PlanMerge.Count, Report.Count]): Tally =
      def at(kind: PlanMerge.Count): Report.Count = counts.getOrElse(kind, Report.Count(0))
      Tally(
        sourcesMerged = at(PlanMerge.Count.SourcesMerged),
        sourcesByScore = at(PlanMerge.Count.SourcesByScore),
        sourcesRenamed = at(PlanMerge.Count.SourcesRenamed),
        aliases = at(PlanMerge.Count.Aliases),
        findingsMerged = at(PlanMerge.Count.FindingsMerged),
        assetsMerged = at(PlanMerge.Count.AssetsMerged),
        attestationsReanchored = at(PlanMerge.Count.AttestationsReanchored),
        attestationsDropped = at(PlanMerge.Count.AttestationsDropped),
        selfLoopsDropped = at(PlanMerge.Count.SelfLoopsDropped),
        articlesThreeWay = at(PlanMerge.Count.ArticlesThreeWay),
        articlesFastForward = at(PlanMerge.Count.ArticlesFastForward),
        articlesBoth = at(PlanMerge.Count.ArticlesBoth),
        articlesFromFile = at(PlanMerge.Count.ArticlesFromFile),
        eventsMerged = at(PlanMerge.Count.EventsMerged),
        goalsMerged = at(PlanMerge.Count.GoalsMerged),
        queueMerged = at(PlanMerge.Count.QueueMerged),
        redirects = at(PlanMerge.Count.Redirects),
        placesMerged = at(PlanMerge.Count.PlacesMerged),
        periodsMerged = at(PlanMerge.Count.PeriodsMerged)
      )

  final case class Question(
      id: PlanQuestions.Id,
      kind: PlanQuestions.Text,
      severity: PlanQuestions.Text,
      entity: Record.Kind,
      title: PlanQuestions.Text,
      left: Option[Side],
      right: Option[Side],
      why: Vector[PlanQuestions.Text],
      options: Vector[PlanQuestions.Text],
      suggested: Option[PlanQuestions.Text],
      condition: Option[Condition],
      decision: Option[PlanQuestions.Text],
      decidedBy: Option[PlanQuestions.Text],
      detail: Option[Detail]
  ) derives KindlingsJsonValueCodec:
    def model: Either[Problems, Report.Question] =
      for
        _ <- Either.cond(
          detail.forall(
            _.text.forall(_.hunks.forall(hunk => hunk.conflict || (hunk.base.isEmpty && hunk.right.isEmpty)))
          ),
          (),
          invalid
        )
        category <- PlanQuestions.Kind.values.find(_.wire == kind).toRight(invalid)
        priority <- severity match
          case value if value == PlanQuestions.Text("blocking") => Right(PlanQuestions.Severity.Blocking)
          case value if value == PlanQuestions.Text("default")  => Right(PlanQuestions.Severity.Default)
          case value if value == PlanQuestions.Text("info")     => Right(PlanQuestions.Severity.Info)
          case _                                                => Left(invalid)
        owner <- Kind.fromRecord(entity).toRight(invalid)
        alternatives <- sequence(
          options.map(text => PlanQuestions.Alternative.values.find(_.wire == text).toRight(invalid))
        )
        suggestion <- suggested.fold[Either[Problems, Option[PlanQuestions.Choice]]](Right(None))(value =>
          PlanQuestions.Choice.read(value).map(Some(_))
        )
        selected <- decision match
          case None        => Either.cond(decidedBy.isEmpty, None, invalid)
          case Some(value) =>
            for
              choice <- PlanQuestions.Choice.read(value)
              by <- decidedBy match
                case Some(value) if value == PlanQuestions.Text("resolution") =>
                  Right(PlanQuestions.DecidedBy.Resolution)
                case Some(value) if value == PlanQuestions.Text("policy")     => Right(PlanQuestions.DecidedBy.Policy)
                case Some(value) if value == PlanQuestions.Text("default")    => Right(PlanQuestions.DecidedBy.Default)
                case Some(value) if value == PlanQuestions.Text("remembered") =>
                  Right(PlanQuestions.DecidedBy.Remembered)
                case _ => Left(invalid)
            yield Some(PlanQuestions.Decision(choice, by))
        when <- condition.fold[Either[Problems, Option[PlanQuestions.Condition]]](Right(None))(_.model.map(Some(_)))
      yield this
        .into[Report.Question]
        .withFieldConst(_.kind, category)
        .withFieldConst(_.severity, priority)
        .withFieldConst(_.entity, owner)
        .withFieldRenamed(_.why, _.rationale)
        .withFieldComputed(_.left, _.left.map(_.model))
        .withFieldComputed(_.right, _.right.map(_.model))
        .withFieldConst(_.options, alternatives)
        .withFieldConst(_.suggested, suggestion)
        .withFieldConst(_.condition, when)
        .withFieldConst(_.decision, selected)
        .withFieldComputed(_.detail, _.detail.map(_.model))
        .transform

  final case class Side(uid: Id[Record], label: PlanRelabels.Label, lines: Vector[PlanQuestions.Text])
      derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Side = this.transformInto[PlanQuestions.Side]
  final case class Condition(issue: PlanQuestions.Id, when: PlanQuestions.Text) derives KindlingsJsonValueCodec:
    def model: Either[Problems, PlanQuestions.Condition] =
      PlanQuestions.Alternative.values.find(_.wire == when).toRight(invalid).map { found =>
        this.into[PlanQuestions.Condition].withFieldConst(_.when, found).transform
      }
  final case class Field(field: PlanQuestions.Text, left: Option[PlanQuestions.Text], right: Option[PlanQuestions.Text])
      derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Field = this.into[PlanQuestions.Field].withFieldRenamed(_.field, _.name).transform
  final case class Hunk(
      conflict: Boolean,
      base: Vector[Diff3.Line],
      left: Vector[Diff3.Line],
      right: Vector[Diff3.Line]
  ) derives KindlingsJsonValueCodec:
    def model: Diff3.Hunk =
      if conflict then Diff3.Hunk.Conflict(base = base, left = left, right = right) else Diff3.Hunk.Agreed(left)
  final case class Comparison(base: Option[Diff3.Text], left: Diff3.Text, right: Diff3.Text, hunks: Vector[Hunk])
      derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Comparison = this
      .into[PlanQuestions.Comparison]
      .withFieldComputed(_.result, value => Diff3.Result(value.hunks.map(_.model)))
      .transform
  final case class Span(start: Option[Year], end: Option[Year]) derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Range = this.transformInto[PlanQuestions.Range]
  final case class Place(
      leftGeometry: Option[PlanQuestions.Text],
      rightGeometry: Option[PlanQuestions.Text],
      leftSpan: Option[Span],
      rightSpan: Option[Span]
  ) derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Place = this
      .into[PlanQuestions.Place]
      .withFieldComputed(_.leftGeometry, _.leftGeometry.map(PlanQuestions.Geometry.lift.carried(_)))
      .withFieldComputed(_.rightGeometry, _.rightGeometry.map(PlanQuestions.Geometry.lift.carried(_)))
      .withFieldComputed(_.leftSpan, _.leftSpan.map(_.model))
      .withFieldComputed(_.rightSpan, _.rightSpan.map(_.model))
      .transform
  final case class Detail(fields: Vector[Field], text: Option[Comparison], place: Option[Place])
      derives KindlingsJsonValueCodec:
    def model: PlanQuestions.Detail = this
      .into[PlanQuestions.Detail]
      .withFieldComputed(_.fields, _.fields.map(_.model))
      .withFieldComputed(_.text, _.text.map(_.model))
      .withFieldComputed(_.place, _.place.map(_.model))
      .transform

  type Json = Json.T
  object Json extends Newtype[String, Pure]:
    def encoded(value: ReportRow): Json = carry(writeToString(value))
    def parsed(value: Json): Either[Problems, Report] =
      Try(readFromString[ReportRow](unwrap(value)).model).toEither.left.map(_ => invalid).flatten.left.map(_ => invalid)
