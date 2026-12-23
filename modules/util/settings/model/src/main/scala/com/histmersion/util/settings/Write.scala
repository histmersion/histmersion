package com.histmersion.util.settings

import com.histmersion.domain.kernel.problem.{Outcome, Problem as KernelProblem, Problems}
import com.histmersion.kernel.Newtype
import com.histmersion.util.nonempty.NonEmptyVector
import io.github.iltotore.iron.constraint.any.Pure

final case class Write(edits: NonEmptyVector[Write.Edit], expected: Option[Page.File.Version], consent: Write.Consent)
    derives CanEqual:
  def checked(catalogue: Catalogue): Either[Problems, Vector[Write.Note]] =
    val judged = lastOfEach.map(edit =>
      catalogue.setting(edit.key).toRight(Write.Problem.Unknown(edit.key)).flatMap(edit.judged(_, consent))
    )
    NonEmptyVector.from(judged.collect { case Left(problem) => problem }) match
      case Some(problems) => Left(problems)
      case None           => Right(judged.collect { case Right(Some(note)) => note })

  def lastOfEach: Vector[Write.Edit] = edits.toVector.reverse.distinctBy(_.key).reverse

  def reach: Setting.Reach =
    if edits.toVector.exists(_.key.reach == Setting.Reach.Administrative) then Setting.Reach.Administrative
    else Setting.Reach.Ordinary

  def ordinary: Either[Problems, Write] =
    NonEmptyVector
      .from(
        lastOfEach
          .filter(_.key.reach == Setting.Reach.Administrative)
          .map(edit => Write.Problem.Administrative(edit.key))
      )
      .toLeft(this)

  def unlocked(readings: Vector[Setting.Reading]): Either[Problems, Unit] =
    val locked = lastOfEach.flatMap(edit =>
      readings.find(_.setting.key == edit.key).flatMap(_.lock).map {
        case Setting.Lock.Substituted    => Write.Problem.Substituted(edit.key)
        case Setting.Lock.Included(file) => Write.Problem.Included(edit.key, file)
      }
    )
    NonEmptyVector.from(locked).toLeft(())

object Write:
  enum Edit derives CanEqual:
    case Set(setting: Setting.Key, value: Typed)
    case Unset(setting: Setting.Key)

    def key: Setting.Key = this match
      case Set(setting, _) => setting
      case Unset(setting)  => setting

    private[settings] def judged(setting: Setting, consent: Consent): Either[Problem, Option[Note]] =
      (this, setting.credential) match
        case (Unset(_), _) | (Set(_, _), None)                       => Right(None)
        case (Set(key, _), Some(Setting.Credential.FromEnvironment)) =>
          Left(Problem.OnlyFromEnvironment(key, setting.variable))
        case (Set(key, value), Some(Setting.Credential.Reference)) =>
          Setting.Text.lift.carried(value).disclosed(Setting.Credential.Reference).form match
            case Setting.Form.Plain                                  => Left(Problem.NotAReference(key))
            case Setting.Form.Literal if consent == Consent.Withheld => Left(Problem.LiteralWithheld(key))
            case Setting.Form.Literal                                => Right(Some(Note.LiteralKept(key)))
            case Setting.Form.Unset | Setting.Form.Environment | Setting.Form.Vault => Right(None)

  type Typed = Typed.T
  object Typed extends Newtype[String, Pure]

  enum Consent derives CanEqual:
    case Given, Withheld

  enum Created derives CanEqual:
    case Created, Updated

  type Backup = Backup.T
  object Backup extends Newtype[String, Pure]

  enum Note derives CanEqual:
    case LiteralKept(key: Setting.Key)
    case Shadowed(key: Setting.Key, variable: Setting.Variable)

  final case class Restarted(key: Setting.Key, reason: Setting.Restart) derives CanEqual

  def restarts(catalogue: Catalogue, keys: Vector[Setting.Key]): Vector[Restarted] =
    keys.flatMap(key =>
      catalogue.setting(key).map(_.change) match
        case Some(Setting.Change.SetOnce(reason)) => Vector(Restarted(key, reason))
        case Some(Setting.Change.Rebuilt) | None  => Vector.empty
    )

  final case class Written(
      file: Page.File,
      changed: Vector[Setting.Key],
      unchanged: Vector[Setting.Key],
      backup: Option[Backup],
      created: Created,
      restarts: Vector[Restarted],
      notes: Vector[Note],
      restart: Page.Restart
  ) derives CanEqual

  enum Problem extends KernelProblem derives CanEqual:
    case NothingToChange
    case Unknown(key: Setting.Key)
    case WrongKind(key: Setting.Key, kind: Setting.Kind)
    case OnlyFromEnvironment(key: Setting.Key, variable: Option[Setting.Variable])
    case NotAReference(key: Setting.Key)
    case LiteralWithheld(key: Setting.Key)
    case Changed(expected: Page.File.Version, found: Page.File.Version)
    case Substituted(key: Setting.Key)
    case Included(key: Setting.Key, file: Setting.Lock.File)
    case NotReadBack(key: Setting.Key)
    case Administrative(key: Setting.Key)

    def outcome: Outcome = this match
      case Administrative(_) => Outcome.Refused
      case NothingToChange | Unknown(_) | WrongKind(_, _) | OnlyFromEnvironment(_, _) | NotAReference(_) |
          LiteralWithheld(_) =>
        Outcome.Usage
      case Changed(_, _) | Substituted(_) | Included(_, _) => Outcome.Conflict
      case NotReadBack(_)                                  => Outcome.Fault
