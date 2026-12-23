package com.histmersion
package domain.library.managers

import domain.automation.agents.RunOptions
import domain.automation.managers.{Cron, Manager, Supervisor}
import domain.automation.workflows.ManagerKindDefinition
import domain.kernel.creator.Creator
import domain.kernel.principal.SystemRole
import domain.kernel.problem.{Outcome, Problem, Problems}
import domain.library.Citekey
import domain.library.workflows.EnrichSource
import kernel.Newtype
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

final class EnrichKind(sources: EnrichKind.Sources, options: RunOptions.Writer) extends ManagerKindDefinition:
  def kind: ManagerKindDefinition.Kind = EnrichKind.kind
  def creator: Creator = LibraryKinds.creator(Creator.Workflow("enrich-manager"))
  def actsAs: SystemRole = SystemRole.LibraryHousework
  def items: Vector[ManagerKindDefinition.ItemKind] = Vector(
    ManagerKindDefinition.ItemKind(
      EnrichKind.item,
      ManagerKindDefinition.Work.Pipeline(EnrichSource.definition.id),
      LibraryKinds.enrich,
      ManagerKindDefinition.ItemKind.Model.Uses,
      EnrichSource.definition.roles,
      Vector.empty
    )
  )
  def cron: Option[Cron.Text] = None
  def defaults: Manager.Config = Manager.Config.empty
  def settingsKeys: Vector[ManagerKindDefinition.SettingKey] = LibraryKinds.common

  def target(item: ManagerKindDefinition.Item, asked: Manager.Item.Target): Either[Problems, Manager.Item.Target] =
    for
      citekey <- EnrichKind.citekey(asked).toRight(NonEmptyVector.one(EnrichKind.Refused.NotSource(asked)))
      current <- sources.current(citekey)
      found <- current.toRight(NonEmptyVector.one(EnrichKind.Refused.NotSource(asked)))
    yield Manager.Item.Target.lift.carried(found)

  def expand(
      manager: Manager,
      item: ManagerKindDefinition.Item,
      asked: Vector[Manager.Item.Target],
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    asked.foldLeft[Either[Problems, ManagerKindDefinition.Expansion]](
      Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
    )((done, target) =>
      for
        kept <- done
        found <- expanded(manager, target)
      yield ManagerKindDefinition.Expansion(kept.added ++ found.added, kept.skipped ++ found.skipped)
    )

  private def expanded(
      manager: Manager,
      target: Manager.Item.Target
  ): Either[Problems, ManagerKindDefinition.Expansion] =
    EnrichKind.citekey(target).fold[Either[Problems, Option[Citekey]]](Right(None))(sources.current).flatMap {
      case Some(citekey) =>
        Right(ManagerKindDefinition.Expansion(Vector(EnrichKind.added(manager, citekey)), Vector.empty))
      case None =>
        sources.cited(target).flatMap {
          case None        => Left(NonEmptyVector.one(EnrichKind.Refused.Unknown(target)))
          case Some(cited) =>
            cited.distinct.foldLeft[Either[Problems, ManagerKindDefinition.Expansion]](
              Right(ManagerKindDefinition.Expansion(Vector.empty, Vector.empty))
            )((done, citekey) =>
              for
                kept <- done
                why <- sources.enriched(citekey)
              yield why match
                case None    => kept.modify(_.added).using(_ :+ EnrichKind.added(manager, citekey))
                case Some(r) =>
                  kept
                    .modify(_.skipped)
                    .using(
                      _ :+ ManagerKindDefinition.Skipped(
                        Manager.Item.Target.lift.carried(citekey),
                        EnrichKind.Text.enriched(citekey, r)
                      )
                    )
            )
        }
    }

  def added(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] = Right(())
  def fire(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)
  def refill(manager: Manager, site: ManagerKindDefinition.Site): Either[Problems, Vector[Manager.Item.Added]] =
    Right(Vector.empty)

  def dispatch(
      manager: Manager,
      item: Manager.Item,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Dispatch] =
    EnrichKind.citekey(item.target).fold[Either[Problems, Option[Citekey]]](Right(None))(sources.current).flatMap {
      case None =>
        Right(
          ManagerKindDefinition.Dispatch
            .Settle(Manager.Item.Status.Cancelled, Manager.Item.Outcome("the source no longer exists"))
        )
      case Some(citekey) =>
        val asked = item.origin == Manager.Item.Origin.Person
        (if asked then Right(None) else sources.enriched(citekey)).map {
          case Some(why) =>
            ManagerKindDefinition.Dispatch.Settle(Manager.Item.Status.Done, EnrichKind.Text.settled(why))
          case None =>
            ManagerKindDefinition.Dispatch.Start(
              EnrichSource.definition.id,
              item.state,
              options.written(
                RunOptions.none
                  .modify(_.modelFor)
                  .setTo(Supervisor.overrides(manager.config, EnrichSource.definition.roles))
              ),
              manager.config.budgetUsd.map(Manager.Config.Usd.budget)
            )
        }
    }

  def evaluate(
      manager: Manager,
      item: Manager.Item,
      settled: ManagerKindDefinition.Settled,
      site: ManagerKindDefinition.Site
  ): Either[Problems, ManagerKindDefinition.Verdict] =
    Right(ManagerKindDefinition.Verdict.Finished(Manager.Item.Outcome("enriched"), item.state))

  def afterDone(manager: Manager, item: Manager.Item, site: ManagerKindDefinition.Site): Either[Problems, Unit] =
    Right(())
  def marks(item: Manager.Item): Vector[ManagerKindDefinition.Mark] = Vector.empty

object EnrichKind:
  def kind: ManagerKindDefinition.Kind = ManagerKindDefinition.Kind("enrich")
  def item: ManagerKindDefinition.Item = ManagerKindDefinition.Item("source-enrich")
  def manager: Manager.Id = Manager.Id("enrich")

  trait Sources:
    def current(citekey: Citekey): Either[Problems, Option[Citekey]]
    def enriched(citekey: Citekey): Either[Problems, Option[Enriched]]
    def cited(target: Manager.Item.Target): Either[Problems, Option[Vector[Citekey]]]

  enum Refused extends Problem derives CanEqual:
    case NotSource(target: Manager.Item.Target)
    case Unknown(target: Manager.Item.Target)
    def outcome: Outcome = Outcome.NotFound

  def added(manager: Manager, citekey: Citekey): Manager.Item.Added = Manager.Item.Added(
    Manager.Item.Key(manager.id, item, Manager.Item.Target.lift.carried(citekey)),
    Manager.Item.Priority.person,
    None,
    Manager.Item.State.empty,
    Manager.Item.Origin.Person
  )

  def ingested(citekey: Citekey): Manager.Item.Added = Manager.Item.Added(
    Manager.Item.Key(manager, item, Manager.Item.Target.lift.carried(citekey)),
    Manager.Item.Priority(0),
    None,
    Manager.Item.State.empty,
    Manager.Item.Origin.Ingest
  )

  private def citekey(target: Manager.Item.Target): Option[Citekey] =
    Citekey.lift.parsed(target).toOption

  private object Text extends Newtype[String, Pure]:
    def settled(why: Enriched): Manager.Item.Outcome =
      Manager.Item.Outcome.lift.carried(carry(s"already enriched: ${unwrap(lift.carried(why))}"))
    def enriched(citekey: Citekey, why: Enriched): ManagerKindDefinition.Note =
      ManagerKindDefinition.Note.lift.carried(
        carry(s"[[${unwrap(lift.carried(citekey))}]]: ${unwrap(lift.carried(why))}")
      )

  type Enriched = Enriched.T
  object Enriched extends Newtype[String, Pure]
