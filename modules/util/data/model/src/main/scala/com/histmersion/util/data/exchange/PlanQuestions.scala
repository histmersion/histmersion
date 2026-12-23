package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id as EntityId
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.kernel.time.Year
import kernel.Newtype
import util.data.backup.Backup
import util.data.exchange.Kind as RecordKind
import util.identity.Record
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.any.Pure

import java.nio.charset.StandardCharsets.UTF_8
import java.security.MessageDigest

final case class PlanQuestions(drafts: Vector[PlanQuestions.Issue]):
  import PlanQuestions.*

  def resolved(
      answers: Vector[Answer],
      remembered: Map[Id, Choice],
      editions: Option[Editions],
      invalid: Map[Id, Problems] = Map.empty
  ): Result =
    val all = drafts.distinctBy(_.id)
    val byId = all.map(issue => issue.id -> issue).toMap
    val errors = Vector.newBuilder[Problems]
    val applied = Vector.newBuilder[Answer]
    val supplied = answers.flatMap { answer =>
      byId.get(answer.issue) match
        case None if remembered.get(answer.issue).contains(answer.choice) =>
          applied += answer
          None
        case None =>
          errors += NonEmptyVector.one(Refused.Stale(answer.issue))
          None
        case Some(issue) if !issue.options.contains(answer.choice.kind) =>
          errors += NonEmptyVector.one(Refused.Alternative(answer.issue, answer.choice.kind))
          None
        case Some(_) if answer.choice.checked.isLeft =>
          answer.choice.checked.left.foreach(errors += _)
          None
        case Some(_) if invalid.contains(answer.issue) =>
          errors += invalid(answer.issue)
          None
        case Some(_) => Some(answer.issue -> answer)
    }.toMap
    def decision(issue: Issue): Option[Decision] =
      supplied
        .get(issue.id)
        .map(answer => Decision(answer.choice, DecidedBy.Resolution))
        .orElse(
          Option
            .when(issue.kind == Kind.YearDiffers && editions.contains(Editions.Merge))(
              issue.suggested.map(choice => Decision(choice, DecidedBy.Policy))
            )
            .flatten
        )
        .orElse(
          remembered
            .get(issue.id)
            .filter(choice => issue.options.contains(choice.kind))
            .map(Decision(_, DecidedBy.Remembered))
        )
        .orElse(
          Option.when(issue.severity == Severity.Default)(issue.suggested.map(Decision(_, DecidedBy.Default))).flatten
        )
    def standing(id: Id, seen: Set[Id]): Standing =
      byId.get(id).flatMap(_.condition) match
        case None                                                                        => Standing.Live
        case Some(condition) if seen(condition.issue) || !byId.contains(condition.issue) => Standing.Live
        case Some(condition)                                                             =>
          standing(condition.issue, seen + id) match
            case Standing.Dropped     => Standing.Dropped
            case Standing.Conditional => Standing.Conditional
            case Standing.Live        =>
              decision(byId(condition.issue)) match
                case None                                                 => Standing.Conditional
                case Some(chosen) if chosen.choice.kind == condition.when => Standing.Live
                case Some(chosen) if chosen.by == DecidedBy.Default       => Standing.Conditional
                case Some(_)                                              => Standing.Dropped
    val live = all.flatMap { issue =>
      standing(issue.id, Set.empty) match
        case Standing.Dropped                               => None
        case state @ (Standing.Live | Standing.Conditional) =>
          val condition = if state == Standing.Live then None else issue.condition
          Some(Resolved(issue, condition, decision(issue)))
    }
    val included = live.map(_.issue.id).toSet
    supplied.keys.toVector.sorted.filterNot(included).foreach { id =>
      byId(id).condition.foreach(condition => errors += NonEmptyVector.one(Refused.Conditional(id, condition)))
    }
    Result(
      live.sortBy(issue =>
        (issue.issue.severity.ordinal, issue.condition.nonEmpty, issue.issue.entity.ordinal, issue.issue.id)
      ),
      errors.result().distinct,
      applied = applied.result(),
      used = supplied.values.toVector.filter(answer => included(answer.issue)).sortBy(_.issue),
      declaration = live
    )

object PlanQuestions:
  type Id = Id.T
  object Id extends Newtype[String, Pure]:
    def of(
        kind: Kind,
        entity: RecordKind,
        right: Vector[EntityId[Record]],
        left: Vector[EntityId[Record]],
        rightRev: BundlePlan.Rev,
        leftRev: BundlePlan.Rev,
        extra: Text
    ): Id =
      val text = Vector(
        unwrap(lift.carried(kind.wire)),
        right.map(_.toString).sorted.mkString(","),
        left.map(_.toString).sorted.mkString(","),
        unwrap(lift.carried(rightRev)),
        unwrap(lift.carried(leftRev)),
        unwrap(lift.carried(extra))
      ).mkString("\u0000")
      val prefix = kind match
        case Kind.BodyDiffers   => "O"
        case Kind.AliasConflict => "L"
        case Kind.SameWork | Kind.CitekeyCollision | Kind.DoiDiffers | Kind.YearDiffers | Kind.StatusDiffers |
            Kind.TitleDiffers | Kind.AuthorsDiffers | Kind.SummaryDiffers | Kind.NotesDiffers | Kind.PeriodDiffers |
            Kind.ChangedBothSides | Kind.DeletedThereChangedHere | Kind.ArticleDiverged | Kind.LabelTaken |
            Kind.FindingNearDuplicate | Kind.AttestationUnanchored | Kind.PlaceDiffers | Kind.NamedPeriodDiffers |
            Kind.GoalPlanDiffers =>
          entity match
            case RecordKind.Source         => "S"
            case RecordKind.Finding        => "F"
            case RecordKind.Article        => "A"
            case RecordKind.ArticleVersion => "V"
            case RecordKind.Asset          => "X"
            case RecordKind.AssetLink      => "K"
            case RecordKind.Attestation    => "T"
            case RecordKind.Event          => "E"
            case RecordKind.Goal           => "G"
            case RecordKind.QueueItem      => "Q"
            case RecordKind.Place          => "P"
            case RecordKind.Period         => "N"
      val digest =
        MessageDigest.getInstance("SHA-256").digest(text.getBytes(UTF_8)).map(byte => f"${byte & 0xff}%02x").mkString
      carry(prefix + "-" + digest.take(8))

  type Text = Text.T
  object Text extends Newtype[String, Pure]:
    private[exchange] def read(value: String): Text = carry(value)

    def backedUp(file: Backup.File): Text = carry(s"a backup was taken before this import: $file")

    def leftOut(owner: BundlePlan.Line, target: EntityId[Record]): Text =
      carry(
        s"${owner.kind.entry} ${owner.label}: its link to record ${target.toString} is left out, as that record is neither " +
          "here nor in the bundle"
      )

    private[PlanQuestions] def choice(value: Choice): Text =
      carry(unwrap(value.kind.wire) + value.argument.fold("")(argument => ":" + unwrap(lift.carried(argument))))

    private[PlanQuestions] def parsed(value: Text): Either[Problems, Choice] =
      val text = unwrap(value).trim
      val separator = text.indexOf(':')
      val kind = if separator < 0 then text else text.take(separator)
      val argument = Option.when(separator >= 0)(PlanRelabels.Label.lift.carried(carry(text.drop(separator + 1).trim)))
      Alternative.values
        .find(value => unwrap(value.wire) == kind)
        .toRight(NonEmptyVector.one(Refused.Unknown(value)))
        .flatMap { alternative =>
          val choice = Choice(alternative, argument)
          choice.checked.map(_ => choice)
        }

    private[PlanQuestions] def checked(value: Choice): Either[Problems, Unit] =
      val needsArgument = value.kind match
        case Alternative.Map | Alternative.RenameLeft | Alternative.RenameRight | Alternative.File => true
        case Alternative.Both | Alternative.KeepLeft | Alternative.KeepRight | Alternative.Concat | Alternative.Hull |
            Alternative.Merge | Alternative.KeepUnanchored | Alternative.Drop =>
          false
      val valid = if needsArgument then value.argument.exists(argument => unwrap(lift.carried(argument)).trim.nonEmpty)
      else value.argument.isEmpty
      if valid then Right(()) else Left(NonEmptyVector.one(Refused.Argument(value.kind)))

  enum Kind derives CanEqual:
    case SameWork, CitekeyCollision, DoiDiffers, YearDiffers, StatusDiffers, TitleDiffers, AuthorsDiffers,
      SummaryDiffers, NotesDiffers, PeriodDiffers, BodyDiffers, ChangedBothSides, DeletedThereChangedHere,
      ArticleDiverged, LabelTaken, AliasConflict, FindingNearDuplicate, AttestationUnanchored, PlaceDiffers,
      NamedPeriodDiffers, GoalPlanDiffers

    def wire: Text = this match
      case SameWork                => Text("same-work")
      case CitekeyCollision        => Text("citekey-collision")
      case DoiDiffers              => Text("doi-differs")
      case YearDiffers             => Text("year-differs")
      case StatusDiffers           => Text("status-differs")
      case TitleDiffers            => Text("title-differs")
      case AuthorsDiffers          => Text("authors-differs")
      case SummaryDiffers          => Text("summary-differs")
      case NotesDiffers            => Text("notes-differs")
      case PeriodDiffers           => Text("period-differs")
      case BodyDiffers             => Text("body-differs")
      case ChangedBothSides        => Text("changed-both-sides")
      case DeletedThereChangedHere => Text("deleted-there-changed-here")
      case ArticleDiverged         => Text("article-diverged")
      case LabelTaken              => Text("label-taken")
      case AliasConflict           => Text("alias-conflict")
      case FindingNearDuplicate    => Text("finding-near-duplicate")
      case AttestationUnanchored   => Text("attestation-unanchored")
      case PlaceDiffers            => Text("place-differs")
      case NamedPeriodDiffers      => Text("named-period-differs")
      case GoalPlanDiffers         => Text("goal-plan-differs")

  enum Alternative derives CanEqual:
    case Map, Both, RenameLeft, RenameRight, KeepLeft, KeepRight, Concat, Hull, File, Merge, KeepUnanchored, Drop

    def wire: Text = this match
      case Map            => Text("map")
      case Both           => Text("both")
      case RenameLeft     => Text("rename-left")
      case RenameRight    => Text("rename-right")
      case KeepLeft       => Text("keep-left")
      case KeepRight      => Text("keep-right")
      case Concat         => Text("concat")
      case Hull           => Text("hull")
      case File           => Text("file")
      case Merge          => Text("merge")
      case KeepUnanchored => Text("keep-unanchored")
      case Drop           => Text("drop")

  enum Severity derives CanEqual:
    case Blocking, Default, Info

  enum Editions derives CanEqual:
    case Merge, Separate

  enum DecidedBy derives CanEqual:
    case Resolution, Policy, Default, Remembered

  private enum Standing derives CanEqual:
    case Live, Conditional, Dropped

  final case class Side(uid: EntityId[Record], label: PlanRelabels.Label, lines: Vector[Text]) derives CanEqual
  final case class Choice(kind: Alternative, argument: Option[PlanRelabels.Label]) derives CanEqual:
    def wire: Text = Text.choice(this)
    def checked: Either[Problems, Unit] = Text.checked(this)
  object Choice:
    def read(value: Text): Either[Problems, Choice] = Text.parsed(value)
  final case class Answer(issue: Id, choice: Choice, text: Option[Diff3.Text]) derives CanEqual
  final case class Condition(issue: Id, when: Alternative) derives CanEqual
  final case class Decision(choice: Choice, by: DecidedBy) derives CanEqual
  final case class Field(name: Text, left: Option[Text], right: Option[Text]) derives CanEqual
  final case class Comparison(base: Option[Diff3.Text], left: Diff3.Text, right: Diff3.Text, result: Diff3.Result)
      derives CanEqual
  type Geometry = Geometry.T
  object Geometry extends Newtype[String, Pure]
  final case class Range(start: Option[Year], end: Option[Year]) derives CanEqual
  final case class Place(
      leftGeometry: Option[Geometry],
      rightGeometry: Option[Geometry],
      leftSpan: Option[Range],
      rightSpan: Option[Range]
  ) derives CanEqual
  final case class Detail(fields: Vector[Field], text: Option[Comparison], place: Option[Place] = None) derives CanEqual
  final case class Issue(
      id: Id,
      kind: Kind,
      entity: RecordKind,
      severity: Severity,
      title: Text,
      left: Option[Side],
      right: Option[Side],
      rationale: Vector[Text],
      options: Vector[Alternative],
      suggested: Option[Choice],
      condition: Option[Condition],
      detail: Option[Detail],
      importable: Set[Alternative]
  ) derives CanEqual
  final case class Resolved(issue: Issue, condition: Option[Condition], decision: Option[Decision]) derives CanEqual
  final case class Result(
      issues: Vector[Resolved],
      errors: Vector[Problems],
      applied: Vector[Answer],
      used: Vector[Answer],
      declaration: Vector[Resolved]
  ):
    def remember: Vector[(Id, Choice)] = declaration
      .filter(_.condition.isEmpty)
      .flatMap(value =>
        value.decision
          .filter(decision => decision.by == DecidedBy.Resolution || decision.by == DecidedBy.Policy)
          .map(decision => value.issue.id -> decision.choice)
      )
    def decision(id: Id): Option[Choice] =
      issues.find(value => value.issue.id == id && value.condition.isEmpty).flatMap(_.decision).map(_.choice)

  enum Refused extends Problem derives CanEqual:
    case Stale(issue: Id)
    case Alternative(issue: Id, choice: PlanQuestions.Alternative)
    case Conditional(issue: Id, condition: Condition)
    case Argument(choice: PlanQuestions.Alternative)
    case Unknown(value: Text)
    def outcome: Outcome = Outcome.Conflict
