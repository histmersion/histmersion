package com.histmersion
package domain.automation.goals

import domain.automation.agents.RunApprovals
import domain.automation.subjects.{AgentRun, Goal, OpenWork, Subject}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import kernel.Newtype
import util.data.exchange.Bundle
import util.database.{Savepoints, SharedMemory, SharedTransactor}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure

import java.time.Clock

trait GoalPlanService:
  def apply(run: AgentRun.Id, plan: OpenWork.Plan, decision: RunApprovals.Decided)(using
      Granted.ResearchWrite,
      Creator
  ): Either[Problems, GoalPlanService.Applied]

object GoalPlanService:
  enum Linked derives CanEqual:
    case Source, Acquisition

  trait Works:
    def link(run: AgentRun.Id, goal: Goal.Slug, work: OpenWork.Work)(using
        Granted.ResearchWrite,
        Creator
    ): Either[Problems, Linked]

  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def of[A](values: Vector[A]): Count = carry(values.size)

  final case class Applied(created: Count, linked: Count, queued: Count, skipped: Vector[Goal.Slug]) derives CanEqual

  object Applied:
    def empty: Applied = Applied(Count(0), Count(0), Count(0), Vector.empty)

  def apply(
      transaction: SharedTransactor & Savepoints,
      goals: GoalService,
      records: GoalRecordService,
      works: Works,
      clock: Clock
  ): GoalPlanService = Implementation(transaction, goals, records, works, clock)

  final class InMemory(memory: SharedMemory, goals: GoalService, records: GoalRecordService, works: Works, clock: Clock)
      extends GoalPlanService:
    private val service = Implementation(memory, goals, records, works, clock)
    def apply(run: AgentRun.Id, plan: OpenWork.Plan, decision: RunApprovals.Decided)(using
        Granted.ResearchWrite,
        Creator
    ): Either[Problems, Applied] = service(run, plan, decision)

  final private class Implementation(
      transaction: SharedTransactor & Savepoints,
      goals: GoalService,
      records: GoalRecordService,
      works: Works,
      clock: Clock
  ) extends GoalPlanService:
    def apply(run: AgentRun.Id, plan: OpenWork.Plan, decision: RunApprovals.Decided)(using
        Granted.ResearchWrite,
        Creator
    ): Either[Problems, Applied] =
      if decision.approved != RunApprovals.Approved.yes then Right(Applied.empty)
      else
        transaction.atomically {
          val slug = Goal.Slug.lift.carried(plan.goal)
          for
            before <- goals.snapshot
            parent <- GoalRecordService.located(before, slug)
            children <- plan.subGoals
              .foldLeft[Either[Problems, Vector[Either[Goal.Slug, Goal.Slug]]]](Right(Vector.empty)) { (before, child) =>
                before.flatMap(done => create(parent, child).map(done :+ _))
              }
            _ <- plan.queries.distinct.foldLeft[Either[Problems, Unit]](Right(())) { (before, query) =>
              before.flatMap(_ =>
                records
                  .link(
                    slug,
                    Goal.Link.Kind.Query,
                    Subject.lift.carried(query),
                    Some(StoredGoal.Notes("from the approved plan"))
                  )
                  .map(_ => ())
              )
            }
            linked <- plan.works.foldLeft[Either[Problems, Vector[Linked]]](Right(Vector.empty)) { (before, work) =>
              before.flatMap(done => works.link(run, slug, work).map(done :+ _))
            }
            current <- goals.snapshot.flatMap(GoalRecordService.located(_, slug))
            at = Bundle.Time.now(clock)
            _ <- goals.put(
              current
                .modify(_.plan)
                .setTo(Some(plan))
                .modify(_.planApprovedAt)
                .setTo(Some(at))
                .modify(_.mark.updated)
                .setTo(at),
              Some(current.mark.updated)
            )
          yield Applied(
            created = Count.of(children.collect { case Right(slug) => slug }),
            linked = Count.of(linked.filter(_ == Linked.Source)),
            queued = Count.of(linked.filter(_ == Linked.Acquisition)),
            skipped = children.collect { case Left(slug) => slug }
          )
        }

    private def create(parent: StoredGoal, child: OpenWork.SubGoal)(using
        Creator
    ): Either[Problems, Either[Goal.Slug, Goal.Slug]] =
      val slug = Goal.Slug.lift.carried(child.slug)
      goals.snapshot.flatMap { state =>
        if state.goals.exists(_.goal.slug == slug) || state.aliases.exists(_.alias == slug) then Right(Left(slug))
        else
          Goal.Slug.named(slug) match
            case None           => Right(Left(slug))
            case Some(accepted) =>
              transaction
                .attempt(
                  records.put(
                    accepted,
                    GoalRecordService.Put(
                      title = Goal.Title.lift.carried(child.title),
                      status = Goal.Status.Planned,
                      notes = child.notes.map(StoredGoal.Notes.lift.carried(_)),
                      tags = child.tags.map(StoredGoal.Tag.lift.carried(_)),
                      regions = parent.regions,
                      start = parent.period.flatMap(_.start),
                      end = parent.period.flatMap(_.end),
                      parent = Some(parent.goal.slug)
                    )
                  )
                )
                .flatMap {
                  case Right(created) => Right(Right(created))
                  case Left(problems) if problems.toVector.forall {
                        case GoalRecordService.Refused.Taken(_) | GoalService.Refused.Taken |
                            GoalService.Refused.Concurrent =>
                          true
                        case _ => false
                      } =>
                    Right(Left(slug))
                  case Left(problems) => Left(problems)
                }
      }
