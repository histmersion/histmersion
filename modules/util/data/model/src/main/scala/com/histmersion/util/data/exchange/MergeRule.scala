package com.histmersion
package util.data.exchange

import domain.kernel.entity.Id
import domain.kernel.problem.{Outcome, Problem, Problems}
import kernel.Newtype
import util.data.registry.{Contribution, Registry}
import util.database.Schema
import util.database.SharedTransactor
import util.identity.{IdentityExchange, OriginService, Record}
import util.nonempty.NonEmptyVector

import io.github.iltotore.iron.constraint.numeric.Positive
import io.scalaland.chimney.dsl.*

import scala.annotation.tailrec
import scala.caps.SharedCapability
import scala.collection.immutable.Set as Values

final case class MergeRule(
    kind: Kind,
    label: Option[MergeRule.Label],
    referable: MergeRule.Referable,
    planning: MergeRule.Planning
) derives CanEqual

object MergeRule:
  final case class Label(table: Schema.Table, column: Schema.Column, projection: Projection = Projection.Whole)
      derives CanEqual

  enum Projection derives CanEqual:
    case Whole
    case Prefix(length: Length)

  type Length = Length.T
  object Length extends Newtype[Int, Positive]

  enum Referable derives CanEqual:
    case Yes, No

  enum Planning derives CanEqual:
    case Active, Inactive

  final class Set[C^] private[MergeRule] (
      registry: Registry,
      bindings: Vector[PlanRules^{C}],
      order: Vector[Int],
      foundation: Set.Foundation
  ) extends MergePlanner.Snapshots:
    import Set.*

    override def texts(request: MergePlanner.Request): Either[Problems, Values[Bundle.Digest]] =
      order.foldLeft[Either[Problems, Values[Bundle.Digest]]](Right(Values.empty)) { (done, index) =>
        for
          found <- done
          needed <- bindings(index).texts(request)
        yield found ++ needed
      }

    def detached(request: MergePlanner.Request): Either[Problems, MergePlanner.Detached] =
      val present = request.entries.map(_.name).distinct.sorted(using Entry.Name.codepoint)
      val unknown = present.find(name => !registry.carried.exists(_._2.name == name))
      val missing = present.find(name => !bindings.exists(_.entries.exists(_.name == name)))
      @tailrec def gathered(rest: List[Int], found: Vector[Captured]): Either[Problems, Vector[Captured]] = rest match
        case Nil           => Right(found)
        case index :: tail =>
          bindings(index).detached(request) match
            case Left(problems)  => Left(problems)
            case Right(snapshot) => gathered(tail, found :+ Captured(bindings(index).owner, snapshot))
      for
        _ <- unknown.map(name => NonEmptyVector.one(Refused.UnknownEntry(name))).toLeft(())
        _ <- missing.map(name => NonEmptyVector.one(Refused.MissingBinding(name))).toLeft(())
        base <- foundation.detached
        captured <- gathered(order.toList, Vector.empty)
      yield Pending(request, base, captured)

    def materialized(
        request: MergePlanner.Request,
        detached: MergePlanner.Detached
    ): Either[Problems, MergePlanner.Input] =
      @tailrec def gathered(rest: List[Captured], found: Vector[PlanRun]): Either[Problems, PlanRuns] = rest match
        case Nil              => Right(PlanRuns(found))
        case captured :: tail =>
          val index = bindings.indexWhere(_.owner == captured.owner)
          if index < 0 then Left(NonEmptyVector.one(Refused.UnknownOwner(captured.owner)))
          else
            bindings(index).materialized(request, captured.snapshot) match
              case Left(problems) => Left(problems)
              case Right(run)     => gathered(tail, found :+ run)
      detached match
        case pending: Pending if pending.request == request =>
          gathered(pending.captured.toList, Vector.empty).flatMap { runs =>
            val missing = runs.foreign
              .map(_.kind)
              .distinct
              .sortBy(_.ordinal)
              .find(kind =>
                registry.mergeRules.exists((owner, rule) => rule.kind == kind && !bindings.exists(_.owner == owner))
              )
            val base = pending.base
            val labels = runs.runs.flatMap(_.labels.toVector).groupMapReduce(_._1)(_._2)(_ ++ _)
            missing
              .map(kind => NonEmptyVector.one(Refused.MissingBinding(kind.entry)))
              .toLeft(
                MergePlanner.Input(
                  request.manifest,
                  base.here,
                  runs,
                  base.aliases,
                  base.ledger,
                  tombstoned = base.tombstoned,
                  live = base.live ++ runs.local.map(_.uid),
                  labels = labels,
                  remembered = base.remembered,
                  problems = base.problems ++ request.problems,
                  bodies = request.bodies ++ runs.runs.flatMap(_.bodies.toVector).toMap,
                  removedAliases = base.removedAliases,
                  fragments = runs.runs.flatMap(_.fragments.toVector).toMap,
                  notes = request.notes
                )
              )
          }
        case _: Pending => Left(NonEmptyVector.one(Refused.ChangedRequest))
        case _          => Left(NonEmptyVector.one(Refused.UnexpectedSnapshot))

  object Set:
    final private case class Captured(owner: Contribution.Owner, snapshot: PlanRules.Detached)
    final private case class Pending(request: MergePlanner.Request, base: Base, captured: Vector[Captured])
        extends MergePlanner.Detached
    final case class Base(
        here: Bundle.Instance,
        aliases: Map[Id[Record], Id[Record]],
        ledger: Map[Id[Record], MergePlanner.LedgerEntry],
        tombstoned: Values[Id[Record]],
        live: Values[Id[Record]],
        remembered: Map[PlanQuestions.Id, PlanQuestions.Choice],
        problems: Vector[Problems],
        removedAliases: Map[PlanRelabels.Label, Bundle.Time] = Map.empty
    )

    trait Foundation extends SharedCapability:
      def detached: Either[Problems, Base]

    object Foundation:
      def apply(
          origins: OriginService,
          identity: IdentityExchange,
          history: MergeHistory,
          shared: SharedTransactor
      ): Foundation = Implementation(origins, identity, history, shared)

      final private class Implementation(
          origins: OriginService,
          identity: IdentityExchange,
          history: MergeHistory,
          shared: SharedTransactor
      ) extends Foundation:
        def detached: Either[Problems, Base] = shared.readOnly {
          for
            here <- origins.here()
            identities <- identity.snapshot(None)
            previous <- history.snapshot
          yield Base(
            here.transformInto[Bundle.Instance],
            identities.redirects.map(value => value.retired -> value.current).toMap,
            previous.ledger,
            tombstoned = identities.tombstones.map(_.record).toSet,
            live = Values.empty,
            previous.remembered,
            Vector.empty,
            identities.removed
              .map(value => PlanRelabels.Label.lift.carried(value.name) -> Bundle.Time.lift.carried(value.deleted))
              .toMap
          )
        }

    def of[C^](
        registry: Registry,
        bindings: Vector[PlanRules^{C}],
        foundation: Foundation
    ): Either[Problems, MergePlanner.Snapshots^] =
      val owners = registry.owners
      val duplicate = bindings.find(binding => bindings.count(_.owner == binding.owner) > 1).map(_.owner)
      val unknown = bindings.find(binding => !owners.contains(binding.owner)).map(_.owner)
      val wrong = bindings
        .flatMap(binding =>
          binding.entries
            .filterNot(claimed =>
              registry.carried.exists { (owner, entry) =>
                owner == binding.owner && entry == claimed
              }
            )
            .map(_.name)
        )
        .sorted(using Entry.Name.codepoint)
        .headOption
      (duplicate, unknown, wrong) match
        case (Some(owner), _, _)      => Left(NonEmptyVector.one(Refused.DuplicateOwner(owner)))
        case (None, Some(owner), _)   => Left(NonEmptyVector.one(Refused.UnknownOwner(owner)))
        case (None, None, Some(name)) => Left(NonEmptyVector.one(Refused.WrongEntry(name)))
        case (None, None, None)       =>
          val ordered = Vector.newBuilder[Int]
          owners.foreach { owner =>
            var index = 0
            while index < bindings.size do
              if bindings(index).owner == owner then ordered += index
              index += 1
          }
          Right[Problems, MergePlanner.Snapshots^](new Set[C](registry, bindings, ordered.result(), foundation))

    enum Refused extends Problem derives CanEqual:
      case DuplicateOwner(owner: Contribution.Owner)
      case UnknownOwner(owner: Contribution.Owner)
      case WrongEntry(name: Entry.Name)
      case MissingBinding(name: Entry.Name)
      case UnknownEntry(name: Entry.Name)
      case UnexpectedSnapshot
      case ChangedRequest
      def outcome: Outcome = this match
        case DuplicateOwner(_) | UnknownOwner(_) | WrongEntry(_) | UnexpectedSnapshot => Outcome.Fault
        case MissingBinding(_)                                                        => Outcome.Unavailable
        case UnknownEntry(_)                                                          => Outcome.Refused
        case ChangedRequest                                                           => Outcome.Conflict
