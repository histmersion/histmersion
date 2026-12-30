package com.histmersion
package domain.automation.data

import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.stored.{GoalLine, QueueLine}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.database.WriteTx
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.{Bundle, BundlePlan, Carried, Entry, ImportBindings, Kind, MergePlanner, PlanMerge}
import util.data.registry.Contribution
import util.identity.{IdentityExchange, Record, Tombstone}
import util.nonempty.NonEmptyVector

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

object AutomationImports:
  final private case class Renamed(uid: Id[Record], slug: Goal.Slug, at: Bundle.Time)
  final private case class Linked(goal: StoredGoal, links: Vector[(StoredGoal.Link, Option[Id[Record]])]):
    def unlinked: StoredGoal = goal.modify(_.links).setTo(links.map(_._1).filter(_.kind != Goal.Link.Kind.QueueItem))
    def holdsQueueItems: Boolean = links.exists(_._1.kind == Goal.Link.Kind.QueueItem)
    def resolved(items: Map[Id[Record], QueueItem.Id]): StoredGoal = goal
      .modify(_.links)
      .setTo(links.flatMap { (link, uid) =>
        if link.kind != Goal.Link.Kind.QueueItem then Some(link)
        else uid.flatMap(items.get).map(id => link.modify(_.ref).setTo(Number.subject(id)))
      })
  private enum GoalStep:
    case Renames, Rows
  private object GoalStep:
    def of(entries: Vector[Entry], step: Entry.Step): Option[GoalStep] =
      val ranked = entries
        .find(_.record.contains(Kind.Goal))
        .toVector
        .flatMap(_.steps.filter(_.stage == Entry.Stage.Rows))
        .sortBy(_.rank)
      ranked.indexOf(step) match
        case 0 => Some(Renames)
        case 1 => Some(Rows)
        case _ => None
  final private case class Batch(
      goals: Vector[(Linked, Option[Bundle.Time])],
      queue: Vector[(QueueItem, Option[Bundle.Time])],
      renames: Vector[Renamed],
      aliases: Vector[StoredGoal.Alias],
      removedGoals: Vector[(Tombstone, Bundle.Time)],
      removedQueue: Vector[(Tombstone, Bundle.Time)]
  ) extends ImportBindings.Batch:
    def owner: Contribution.Owner = AutomationProtocol.contribution.owner
    def entries: Vector[Entry] = AutomationProtocol.contribution.carried
    def originals: Vector[ImportBindings.Original] = Vector.empty
    def blobs: Set[Bundle.Digest] = Set.empty

  final class Preparation(goals: GoalService, queue: QueueService, site: Carried.Site)
      extends ImportBindings.Preparation:
    def prepare(
        plan: MergePlanner.Result,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    ): Either[Problems, ImportBindings.Batch] =
      val _ = creator
      val _ = blobs
      val written = plan.rows
        .filter(row => row.decision == BundlePlan.Decision.Insert || row.decision == BundlePlan.Decision.FastForward)
        .map(_.line.uid)
        .toSet
      val removed = plan.rows.filter(_.decision == BundlePlan.Decision.Delete).map(_.line.uid).toSet
      for
        current <- goals.snapshot
        work <- queue.snapshot
        incoming <- read[GoalLine](plan.preview, Kind.Goal.entry)
        queued <- read[QueueLine](plan.preview, Kind.QueueItem.entry)
        aliases <- read[GoalLine.Alias](plan.preview, Entry.Name("entities/goal-aliases.ndjson"))
        models <- incoming
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[Linked]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              model <- row.model(Bundle.File.Lines(1))
            yield found :+ Linked(model, model.links.zip(row.links.toVector.flatten.map(_.refUid)))
          }
        items <- queued
          .filter(row => written(row.uid))
          .foldLeft[Either[Problems, Vector[QueueItem]]](Right(Vector.empty)) { (done, row) =>
            for
              found <- done
              model <- row.model.toRight(
                NonEmptyVector.one(Bundle.Refused.InvalidRecord(Kind.QueueItem.entry, Bundle.File.Lines(1)))
              )
              local = work.find(_.mark.uid == model.mark.uid)
            yield found :+ (
              if row.assigned then model
              else local.fold(model)(kept => model.modify(_.actor).setTo(kept.actor).modify(_.goal).setTo(kept.goal))
            )
          }
      yield
        val now = Bundle.Time.now(site.clock)
        val renames = models
          .map(_.goal)
          .flatMap(value =>
            current.goals
              .find(old => old.mark.uid == value.mark.uid && old.goal.slug != value.goal.slug)
              .map(_ => Renamed(value.mark.uid, value.goal.slug, now))
          )
        val stored = models.map(linked =>
          val uid = linked.goal.mark.uid
          linked -> (if renames.exists(_.uid == uid) then Some(now)
                     else current.goals.find(_.mark.uid == uid).map(_.mark.updated))
        )
        Batch(
          stored,
          items.map(value => value -> work.find(_.mark.uid == value.mark.uid).map(_.mark.updated)),
          renames,
          aliases.map(_.transformInto[StoredGoal.Alias]),
          removedGoals = plan.tombstones
            .filter(value => removed(value.record))
            .flatMap(value => current.goals.find(_.mark.uid == value.record).map(old => value -> old.mark.updated)),
          removedQueue = plan.tombstones
            .filter(value => removed(value.record))
            .flatMap(value => work.find(_.mark.uid == value.record).map(old => value -> old.mark.updated))
        )

  final class Writer(goals: GoalService, queue: QueueService, identity: IdentityExchange) extends ImportBindings.Writer:
    def owner: Contribution.Owner = AutomationProtocol.contribution.owner
    def write(
        batch: ImportBindings.Batch,
        dispatch: ImportBindings.Dispatch,
        creator: Creator,
        blobs: ImportBindings.Blobs^
    )(using
        WriteTx,
        Granted.SettingsWrite
    ): Either[Problems, Unit] =
      val _ = blobs
      given Creator = creator
      batch match
        case prepared: Batch if dispatch.entry == Kind.Goal.entry =>
          GoalStep.of(prepared.entries, dispatch.step) match
            case Some(GoalStep.Renames) =>
              prepared.renames.foldLeft[Either[Problems, Unit]](Right(())) { (done, rename) =>
                done.flatMap(_ => goals.rename(rename.uid, rename.slug, rename.at))
              }
            case Some(GoalStep.Rows) =>
              prepared.goals
                .foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                  done
                    .flatMap(_ => goals.imported(row._1.unlinked.modify(_.parentUid).setTo(None), row._2))
                    .flatMap(_ => identity.revive(row._1.goal.mark.uid))
                }
                .flatMap { _ =>
                  prepared.goals.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                    done.flatMap(_ => goals.imported(row._1.unlinked, Some(row._1.goal.mark.updated)))
                  }
                }
                .flatMap { _ =>
                  prepared.removedGoals.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                    done.flatMap(_ => goals.delete(row._1.record, row._2)).flatMap(_ => identity.bury(row._1))
                  }
                }
            case None => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))
        case prepared: Batch if dispatch.entry == Kind.QueueItem.entry =>
          prepared.queue
            .foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
              done.flatMap(_ => queue.put(row._1, row._2)).flatMap(_ => identity.revive(row._1.mark.uid))
            }
            .flatMap { _ =>
              prepared.removedQueue.foldLeft[Either[Problems, Unit]](Right(())) { (done, row) =>
                done.flatMap(_ => queue.remove(row._1.record, row._2)).flatMap(_ => identity.bury(row._1))
              }
            }
            .flatMap(_ => queueLinks(prepared))
        case prepared: Batch =>
          prepared.aliases.foldLeft[Either[Problems, Unit]](Right(())) { (done, alias) =>
            done.flatMap(_ => goals.alias(alias))
          }
        case _ => Left(NonEmptyVector.one(Bundle.Refused.InvalidPage))

    private def queueLinks(prepared: Batch)(using Creator): Either[Problems, Unit] =
      val linked = prepared.goals.map(_._1).filter(_.holdsQueueItems)
      if linked.isEmpty then Right(())
      else
        queue.snapshot.flatMap { items =>
          val ids = items.map(item => item.mark.uid -> item.id).toMap
          linked.foldLeft[Either[Problems, Unit]](Right(())) { (done, goal) =>
            done.flatMap(_ => goals.imported(goal.resolved(ids), Some(goal.goal.mark.updated)))
          }
        }

  private def read[A: JsonValueCodec](entries: Vector[PlanMerge.Entry], name: Entry.Name): Either[Problems, Vector[A]] =
    try Right(entries.filter(_.name == name).map(entry => readFromString[A](Text.raw(entry.payload))))
    catch
      case _: JsonReaderException => Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(name, Bundle.File.Lines(1))))

  private object Number extends Newtype[Int, Pure]:
    def subject(value: QueueItem.Id): Subject = Subject.lift.carried(Text.of(unwrap(lift.carried(value)).toString))
  private object Text extends Newtype[String, Pure]:
    def raw(value: Bundle.Payload): String = unwrap(lift.carried(value))
    def of(value: String): T = carry(value)
