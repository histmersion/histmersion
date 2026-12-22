package com.histmersion
package server

import domain.automation.agents.{Lease, RunRead, RunService, RunState}
import domain.automation.models.ModelRef
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import util.jobs.RunJobs

import hearth.kindlings.optics.syntax.*

import java.util.UUID

abstract class RunReadContract extends RunSurfaceContract:
  private given Creator = Creator.unrecorded
  private def value[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  private def query: RunRead.Query = RunRead.Query(
    states = Set.empty,
    pipelines = Set.empty,
    managers = Set.empty,
    goal = None,
    models = Set.empty,
    providers = Set.empty,
    origins = Set.empty,
    since = None,
    until = None,
    subject = None,
    limit = None,
    before = None,
    upTo = None
  )
  private def settings: RunRead.Settings =
    RunRead.Settings(page = Paging.Size(2), most = Paging.Size(3), facets = Paging.Size(5))

  test("run listing uses total owner order, bounded keyset pages and cursor-aware upTo continuation"):
    withJournal { (runs, leases, journal, _) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("reading-pages:1"), Lease.Ttl(300L)))
      Vector(RunJobs.Target("!"), RunJobs.Target("Aé"), RunJobs.Target("a"), RunJobs.Target("𐀀"), RunJobs.Target(""))
        .foreach { target =>
          val _ = value(
            runs.start(
              lease,
              RunService.Request(RunJobs.Pipeline("scripted"), target, RunJobs.Document("{}"), RunJobs.Dry.No)
            )
          )
        }
      val ordered = value(runs.listed).map(_.row.id)
      val reader = RunRead(runs, journal)
      def page(asked: RunRead.Query): RunRead.Page = value(reader.listed(asked, settings, Set.empty))
      val first = page(query)
      assertEquals(first.entries.map(_.record.row.id), ordered.take(2))
      assertEquals(first.total, RunRead.Count(5))
      assertEquals(first.next, ordered.lift(1))
      val second = page(query.modify(_.before).setTo(first.next))
      val third = page(query.modify(_.before).setTo(second.next))
      assertEquals((first.entries ++ second.entries ++ third.entries).map(_.record.row.id), ordered)
      assertEquals(third.next, None)
      val capped = page(query.modify(_.limit).setTo(Some(Paging.Asked(999))))
      assertEquals(capped.entries.map(_.record.row.id), ordered.take(3))
      val through = page(query.modify(_.limit).setTo(Some(Paging.Asked(999))).modify(_.upTo).setTo(ordered.lift(2)))
      assertEquals(through.entries.map(_.record.row.id), ordered.take(3))
      assertEquals(through.next, ordered.lift(2))
      assertEquals(
        page(query.modify(_.limit).setTo(Some(Paging.Asked(-1)))).entries.map(_.record.row.id),
        ordered.take(2)
      )
      val missing = Id.of[RunJobs.Row](UUID.fromString("00000000-0000-0000-0000-000000000000"))
      assertEquals(
        reader.listed(query.modify(_.before).setTo(Some(missing)), settings, Set.empty).left.toOption.map(_.toVector),
        Some(Vector(RunRead.Refused.MissingCursor(missing)))
      )
      assert(reader.listed(query.modify(_.pipelines).setTo(Set(RunJobs.Pipeline("typo"))), settings, Set.empty).isLeft)
    }

  test("run filters and facets include configured models, count legacy origins and ignore only their own dimension"):
    withJournal { (runs, leases, journal, clock) =>
      val lease = value(leases.takeOver(Lease.Name.agents, Lease.Owner("reading-filters:1"), Lease.Ttl(300L)))
      def create(
          pipeline: RunJobs.Pipeline,
          target: RunJobs.Target,
          manager: RunJobs.Manager,
          model: RunJobs.Model,
          goal: RunJobs.Goal,
          origin: Option[RunJobs.Origin]
      ): RunService.Record =
        value(
          runs.start(
            lease,
            RunService.Request(
              pipeline,
              target,
              RunJobs.Document("{}"),
              RunJobs.Dry.No,
              specification = RunJobs.Specification.empty
                .modify(_.manager)
                .setTo(Some(manager))
                .modify(_.model)
                .setTo(Some(model))
                .modify(_.goal)
                .setTo(Some(goal))
                .modify(_.origin)
                .setTo(origin)
            )
          )
        )
      val a = create(
        RunJobs.Pipeline("alpha"),
        RunJobs.Target("Aé😀"),
        RunJobs.Manager("!"),
        RunJobs.Model("fixture:manual"),
        RunJobs.Goal("g"),
        None
      )
      val b = create(
        RunJobs.Pipeline("alpha"),
        RunJobs.Target("needle Aé"),
        RunJobs.Manager("Aé"),
        RunJobs.Model("fixture:a"),
        RunJobs.Goal("g"),
        Some(RunJobs.Origin("manager"))
      )
      clock.advance(1L)
      val c = create(
        RunJobs.Pipeline("beta"),
        RunJobs.Target("NEEDLE β"),
        RunJobs.Manager("a"),
        RunJobs.Model("local:b"),
        RunJobs.Goal("h"),
        Some(RunJobs.Origin("person"))
      )
      clock.advance(1L)
      val d = create(
        RunJobs.Pipeline("beta"),
        RunJobs.Target("other"),
        RunJobs.Manager(""),
        RunJobs.Model("fixture:c"),
        RunJobs.Goal("h"),
        Some(RunJobs.Origin("ingest"))
      )
      clock.advance(1L)
      val e = create(
        RunJobs.Pipeline("alpha"),
        RunJobs.Target("needle 𐀀"),
        RunJobs.Manager("𐀀"),
        RunJobs.Model("local:d"),
        RunJobs.Goal("g"),
        Some(RunJobs.Origin("scheduler"))
      )
      val reader = RunRead(runs, journal)
      val all = settings.modify(_.page).setTo(Paging.Size(10)).modify(_.most).setTo(Paging.Size(10))
      def page(asked: RunRead.Query): RunRead.Page = value(reader.listed(asked, all, Set.empty))
      val initial = page(query)
      val managers = initial.facets.find(_.dimension == RunRead.Dimension.Manager).getOrElse(fail("no manager facet"))
      assertEquals(
        managers.values.map(_.value),
        Vector(RunRead.Value("!"), RunRead.Value("Aé"), RunRead.Value("a"), RunRead.Value("𐀀"), RunRead.Value(""))
      )
      assertEquals(
        page(query.modify(_.models).setTo(Set(ModelRef.Wire("fixture:manual")))).entries.map(_.record.row.id),
        Vector(a.row.id)
      )
      assertEquals(
        page(query.modify(_.origins).setTo(Set(RunJobs.Origin("person")))).entries.map(_.record.row.id).toSet,
        Set(a.row.id, c.row.id)
      )
      assertEquals(
        page(query.modify(_.subject).setTo(Some(RunRead.Subject("NEEDLE")))).entries.map(_.record.row.id).toSet,
        Set(b.row.id, c.row.id, e.row.id)
      )
      val scoped =
        query.modify(_.goal).setTo(Some(RunJobs.Goal("g"))).modify(_.providers).setTo(Set(ModelRef.Provider("local")))
      val selected = page(scoped)
      assertEquals(selected.entries.map(_.record.row.id), Vector(e.row.id))
      val providers =
        selected.facets.find(_.dimension == RunRead.Dimension.Provider).getOrElse(fail("no provider facet"))
      assertEquals(
        providers.values,
        Vector(
          RunRead.ValueCount(RunRead.Value("fixture"), RunRead.Count(2)),
          RunRead.ValueCount(RunRead.Value("local"), RunRead.Count(1))
        )
      )
      val none = page(scoped.modify(_.states).setTo(Set(RunState.Done)))
      assertEquals(none.total, RunRead.Count(0))
      assertEquals(none.states, Vector(RunRead.StateCount(RunState.Queued, RunRead.Count(1))))
      assert(none.facets.forall(_.values.isEmpty))
      assertEquals(
        page(query.modify(_.since).setTo(Some(a.row.created)).modify(_.until).setTo(Some(d.row.created))).entries
          .map(_.record.row.id)
          .toSet,
        Set(a.row.id, b.row.id, c.row.id)
      )
      assertEquals(
        page(query.modify(_.managers).setTo(Set(RunJobs.Manager("Aé"), RunJobs.Manager("")))).entries
          .map(_.record.row.id)
          .toSet,
        Set(b.row.id, d.row.id)
      )
      assert(value(runs.listed).forall(_.row.starter.isEmpty))
    }
