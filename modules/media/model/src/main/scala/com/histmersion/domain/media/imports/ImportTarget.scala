package com.histmersion
package domain.media.imports

import domain.kernel.problem.{Outcome, Problem as KernelProblem}
import domain.media.assets.{Asset, PictureTarget}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure

final case class ImportTarget(
    target: PictureTarget,
    qid: Option[ImportCheck.Qid],
    sources: ImportTarget.Count,
    findings: ImportTarget.Count,
    preference: ImportTarget.Preference,
    mapped: ImportTarget.Mapped,
    carried: Set[MediaRecord.ExternalId]
):
  private[imports] def outranks(other: ImportTarget): Boolean =
    if sources != other.sources then summon[Ordering[ImportTarget.Count]].gt(sources, other.sources)
    else if findings != other.findings then summon[Ordering[ImportTarget.Count]].gt(findings, other.findings)
    else target.key.precedes(other.target.key)

  private[imports] def eligible(selection: ImportTarget.Selection): Boolean = target match
    case PictureTarget.Source(_) => false
    case PictureTarget.Event(_)  =>
      (selection == ImportTarget.Selection.Wikidata || selection == ImportTarget.Selection.Events) && qid.nonEmpty
    case PictureTarget.Place(_) =>
      mapped == ImportTarget.Mapped.Yes && (selection match
        case ImportTarget.Selection.Wikidata         => qid.nonEmpty
        case ImportTarget.Selection.Events           => false
        case ImportTarget.Selection.Places           => true
        case ImportTarget.Selection.Carrying(scheme) => carried.exists(_.scheme == scheme))

  private[imports] def checked(checks: Vector[ImportCheck], selection: ImportTarget.Selection): Boolean =
    checks.exists { check =>
      check.target == target || (selection == ImportTarget.Selection.Wikidata && qid.nonEmpty && check.qid == qid &&
        (target match
          case PictureTarget.Place(_) => true
          case PictureTarget.Event(_) =>
            check.target match
              case PictureTarget.Event(_)                           => true
              case PictureTarget.Place(_) | PictureTarget.Source(_) => false
          case PictureTarget.Source(_) => false))
    }

object ImportTarget:
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.distinct.size)

  enum Preference derives CanEqual:
    case Site, Other

  enum Mapped derives CanEqual:
    case Yes, No

  enum Selection derives CanEqual:
    case Wikidata, Places, Events
    case Carrying(scheme: MediaRecord.ExternalId.Scheme)

    private[imports] def accepts(target: PictureTarget): Boolean = (target, this) match
      case (PictureTarget.Source(_), _)                              => false
      case (PictureTarget.Place(_), Events)                          => false
      case (PictureTarget.Event(_), Places | Carrying(_))            => false
      case (PictureTarget.Place(_), Wikidata | Places | Carrying(_)) => true
      case (PictureTarget.Event(_), Wikidata | Events)               => true

  enum Refresh derives CanEqual:
    case Reuse, Refresh

  type Limit = Limit.T
  object Limit extends Newtype[Int, Pure]:
    def unbounded: Limit = carry(Int.MaxValue)
    def bound(asked: Option[Limit], fallback: Limit, maximum: Limit): Limit =
      carry(asked.filter(value => unwrap(value) > 0).fold(unwrap(fallback))(unwrap).max(1).min(unwrap(maximum).max(1)))
    private[imports] def take[A](limit: Limit, values: Vector[A]): Vector[A] = values.take(unwrap(limit).max(1))

  final case class Query(
      provider: Asset.Provider,
      selection: Selection,
      target: Option[PictureTarget],
      limit: Limit,
      refresh: Refresh,
      since: Option[Asset.Time]
  )

  enum Problem extends KernelProblem derives CanEqual:
    case Missing(target: PictureTarget)
    case Incompatible(target: PictureTarget, selection: Selection)
    case NoWikidata(target: PictureTarget)
    case MissingCarried(target: PictureTarget, scheme: MediaRecord.ExternalId.Scheme)

    def outcome: Outcome = this match
      case Missing(_)                                                => Outcome.NotFound
      case Incompatible(_, _) | NoWikidata(_) | MissingCarried(_, _) => Outcome.Usage

  private[imports] def ordered(targets: Vector[ImportTarget]): Vector[ImportTarget] =
    targets.sortWith { (left, right) =>
      if left.target.word != right.target.word then left.target.word.compareTo(right.target.word) < 0
      else if left.target match
          case PictureTarget.Event(_)                           => true
          case PictureTarget.Place(_) | PictureTarget.Source(_) => false
      then left.target.key.precedes(right.target.key)
      else if left.preference != right.preference then left.preference == Preference.Site
      else left.outranks(right)
    }

  private[imports] def selected(
      targets: Vector[ImportTarget],
      checks: Vector[ImportCheck],
      query: Query
  ): Either[Problem, Vector[ImportTarget]] =
    query.target match
      case Some(wanted) if !query.selection.accepts(wanted) => Left(Problem.Incompatible(wanted, query.selection))
      case Some(wanted)                                     =>
        targets.find(_.target == wanted).toRight(Problem.Missing(wanted)).flatMap { found =>
          if (query.selection == Selection.Wikidata || query.selection == Selection.Events) && found.qid.isEmpty
          then Left(Problem.NoWikidata(wanted))
          else
            query.selection match
              case Selection.Carrying(scheme) if !found.carried.exists(_.scheme == scheme) =>
                Left(Problem.MissingCarried(wanted, scheme))
              case Selection.Wikidata | Selection.Places | Selection.Events | Selection.Carrying(_) =>
                Right(Vector(found))
        }
      case None =>
        val relevant = checks.filter(check =>
          check.provider == query.provider &&
            (if query.refresh == Refresh.Reuse then true
             else query.since.exists(since => summon[Ordering[Asset.Time]].gteq(check.checked, since)))
        )
        val eligible = ordered(targets.filter(_.eligible(query.selection)))
        val distinct =
          if query.selection != Selection.Wikidata then eligible
          else
            eligible.filter { candidate =>
              candidate.target match
                case PictureTarget.Place(_) =>
                  eligible
                    .filter(other =>
                      (other.target match
                        case PictureTarget.Place(_)                           => other.qid == candidate.qid
                        case PictureTarget.Event(_) | PictureTarget.Source(_) => false
                      )
                    )
                    .sortWith(_.outranks(_))
                    .headOption
                    .contains(candidate)
                case PictureTarget.Event(_) | PictureTarget.Source(_) => true
            }
        Right(Limit.take(query.limit, distinct.filterNot(_.checked(relevant, query.selection))))
