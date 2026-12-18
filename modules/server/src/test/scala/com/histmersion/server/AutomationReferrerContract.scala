package com.histmersion
package server

import domain.automation.goals.{GoalService, StoredGoal}
import domain.automation.subjects.{Goal, Subject}
import domain.automation.worklists.{QueueItem, QueueService}
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.sources.{Deletion, SourceService}
import util.data.exchange.Carried
import util.identity.Ids

import munit.FunSuite

import java.util.Random

abstract class AutomationReferrerContract extends FunSuite:
  import AutomationReferrerContract.*

  protected def withWorld[A](refusing: SourceReferralContract.Refusal)(use: World => A): A

  private def seeded[A](refusing: SourceReferralContract.Refusal)(work: World => Granted.LibraryWrite ?=> A): A =
    withWorld(refusing) { world =>
      given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
      given Creator = SourceReferralContract.manual
      Vector(SourceReferralContract.alpha, SourceReferralContract.beta).foreach { citekey =>
        world.sources
          .put(citekey, SourceReferralContract.written, SourceReferralContract.manual)
          .fold(problems => fail(problems.toString), _ => ())
      }
      val goalSite = site(41)
      Vector(
        goal(goalSite, first, Vector(Goal.Link.Kind.Source -> alphaRef, Goal.Link.Kind.Article -> walls)),
        goal(goalSite, second, Vector(Goal.Link.Kind.Source -> betaRef)),
        goal(goalSite, third, Vector(Goal.Link.Kind.Article -> walls, Goal.Link.Kind.Article -> renamed))
      ).foreach(stored => world.goals.put(stored, None).fold(problems => fail(problems.toString), identity))
      Vector(
        QueueItem.Add(QueueItem.List.Tasks, QueueItem.Text("Read [[zqalpha1990_walls]]"), None, None),
        QueueItem.Add(QueueItem.List.Tasks, QueueItem.Text("zqalpha1990_walls, named without a link"), None, None),
        QueueItem.Add(
          QueueItem.List.Acquire,
          QueueItem.Text("A follow-up"),
          None,
          Some(QueueItem.Reason("cited by [[ZQalpha1990_walls|the walls]]"))
        )
      ).foreach(added => world.queues.add(added).fold(problems => fail(problems.toString), _ => ()))
      work(world)
    }

  private def links(world: World, slug: Goal.Slug): Vector[(Goal.Link.Kind, Subject)] =
    world.goals.snapshot
      .fold(problems => fail(problems.toString), _.goals)
      .find(_.goal.slug == slug)
      .getOrElse(fail(s"no goal $slug"))
      .links
      .map(link => link.kind -> link.ref)

  private def queued(world: World): Vector[QueueItem] =
    world.queues.snapshot.fold(problems => fail(problems.toString), _.sortBy(_.id))

  test("a source's goal links and worklist mentions are reported, not removed, by the dry run"):
    seeded(SourceReferralContract.Refusal.None) { world =>
      val before = queued(world)
      val planned = world.sources
        .delete(SourceReferralContract.alpha, Deletion.Mode.DryRun, SourceReferralContract.manual)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(
        planned.report.counts.filter(_.part == Deletion.Part.GoalLinks),
        Vector(Deletion.Count(Deletion.Part.GoalLinks, Deletion.Rows(1)))
      )
      assertEquals(planned.report.mentions, Vector(Deletion.Mention(1), Deletion.Mention(3)))
      assertEquals(planned.logEntry, None)
      assertEquals(queued(world), before)
      assertEquals(links(world, first), Vector(Goal.Link.Kind.Article -> walls, Goal.Link.Kind.Source -> alphaRef))
    }

  test("deleting a source removes its goal links and logs master's line in the worklog, in one transaction"):
    seeded(SourceReferralContract.Refusal.None) { world =>
      val done = world.sources
        .delete(SourceReferralContract.alpha, Deletion.Mode.Apply, SourceReferralContract.manual)
        .fold(problems => fail(problems.toString), identity)
      assertEquals(done.logEntry, Some(Deletion.LogEntry(4)))
      assertEquals(links(world, first), Vector(Goal.Link.Kind.Article -> walls))
      assertEquals(links(world, second), Vector(Goal.Link.Kind.Source -> betaRef))
      val logged = queued(world).filter(_.list == QueueItem.List.Log)
      assertEquals(logged.map(_.id), Vector(QueueItem.Id(4)))
      assertEquals(logged.map(_.text), Vector(QueueItem.Text("deleted zqalpha1990_walls (A source): 1 goal links")))
      assertEquals(logged.map(_.topic), Vector(Some(QueueItem.Topic.day(TestComposition.clock))))
      assertEquals(logged.map(_.status), Vector(QueueItem.Status.Open))
      assertEquals(logged.map(_.mark.creator), Vector(Creator.Manual(Creator.Part.Known(Creator.Surface.Internal))))
    }

  test("a referrer failing after automation's leaves the goal links and the worklog as they were"):
    seeded(SourceReferralContract.Refusal.AfterResearch) { world =>
      val before = queued(world)
      assert(
        world.sources.delete(SourceReferralContract.alpha, Deletion.Mode.Apply, SourceReferralContract.manual).isLeft
      )
      assert(world.sources.get(SourceReferralContract.alpha).isRight)
      assertEquals(links(world, first), Vector(Goal.Link.Kind.Article -> walls, Goal.Link.Kind.Source -> alphaRef))
      assertEquals(queued(world), before)
    }

  test("an article's rename moves its goal links, except where the goal already links the new slug"):
    seeded(SourceReferralContract.Refusal.None) { world =>
      val moved = world.follow(from = walls, to = renamed).fold(problems => fail(problems.toString), identity)
      assertEquals(moved, Vector(Goal.Link(first, Goal.Link.Kind.Article, renamed)))
      assertEquals(links(world, first), Vector(Goal.Link.Kind.Article -> renamed, Goal.Link.Kind.Source -> alphaRef))
      assertEquals(links(world, third), Vector(Goal.Link.Kind.Article -> renamed, Goal.Link.Kind.Article -> walls))
      assertEquals(links(world, second), Vector(Goal.Link.Kind.Source -> betaRef))
      assertEquals(world.follow(from = walls, to = renamed), Right(Vector.empty))
    }

object AutomationReferrerContract:
  trait Following:
    def apply(from: Subject, to: Subject): Either[Problems, Vector[Goal.Link]]

  final case class World(sources: SourceService, goals: GoalService, queues: QueueService, follow: Following)

  def first: Goal.Slug = Goal.Slug("zq-first")
  def second: Goal.Slug = Goal.Slug("zq-second")
  def third: Goal.Slug = Goal.Slug("zq-third")
  def alphaRef: Subject = Subject.lift.carried(SourceReferralContract.alpha)
  def betaRef: Subject = Subject.lift.carried(SourceReferralContract.beta)
  def walls: Subject = Subject("zq_walls")
  def renamed: Subject = Subject("zq_city_walls")

  def site(seed: Int): Carried.Site =
    Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(seed)), TestComposition.origin)

  def goal(goalSite: Carried.Site, slug: Goal.Slug, linked: Vector[(Goal.Link.Kind, Subject)])(using
      Creator
  ): StoredGoal =
    val mark = goalSite.fresh(summon[Creator])
    StoredGoal(
      goal = Goal(slug, Goal.Title("A goal"), Goal.Status.Planned),
      mark = mark,
      createdAt = mark.updated,
      notes = None,
      tags = Vector.empty,
      regions = Vector.empty,
      period = None,
      parentUid = None,
      plan = None,
      planApprovedAt = None,
      budgetUsd = None,
      links = linked.map((kind, ref) => StoredGoal.Link(kind, ref, None, mark.updated)),
      schedules = Vector.empty
    )
