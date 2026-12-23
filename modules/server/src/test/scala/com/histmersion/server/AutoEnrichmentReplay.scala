package com.histmersion
package server

import domain.automation.agents.{Lease, RunService}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.{Principal, User}
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.acquisition.Worklist
import domain.library.sources.{Patch, Source}
import domain.library.workflows.{AutoEnrich, AutoEnrichment}
import kernel.boundary.text.Show.shown
import util.jobs.RunJobs
import util.runtime.{Live, Scope, Serial}

import hearth.kindlings.optics.syntax.*
import munit.Assertions

object AutoEnrichmentReplay extends Assertions:
  private def value[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  def verify(world: CurrencyWorkflowContract.World): Unit =
    val principal = Principal.Person(RunServiceContract.ids(world.clock).next[User]())
    val grant = Granted.LibraryWrite(principal)
    val creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Rest))
    val key = CurrencyWorkflowContract.old
    val _ = value(
      world.sources.put(key, ApprovalEffectsContract.source.modify(_.notes).setTo(None), creator)(using grant)
    )
    val lease = value(world.storage.leases.takeOver(Lease.Name.agents, Lease.Owner("auto-enrich:1"), Lease.Ttl(300L)))
    val dispatch = new AutoEnrichment.Dispatch:
      def ready(): Either[Problems, Unit] = Right(())
      def start(citekey: Citekey, by: Creator)(using
          called: Granted.LibraryWrite
      ): Either[Problems, AutoEnrichment.Queued] =
        world.storage.runs
          .start(
            lease,
            RunService.Request(
              RunJobs.Pipeline("enrich-source"),
              RunJobs.Target.lift.carried(citekey),
              RunJobs.Document("{}"),
              RunJobs.Dry.No,
              starter = Some(called.principal)
            )
          )(using by)
          .map(record => AutoEnrichment.Queued.Run(record.row.id))
    val settings = Live.fixed(AutoEnrich.Settings(agents = AutoEnrich.Switch.On, autoEnrich = AutoEnrich.Switch.On))
    val hook = AutoEnrichment(world.sources, world.storage.runs, dispatch, settings, ServerAnswers(), Serial())
    val notes = Scope.supervised {
      val first = Scope.fork(hook.stored(key, creator)(using grant))
      val second = Scope.fork(hook.stored(key, creator)(using grant))
      Vector(value(first.join()), value(second.join())).flatten
    }
    val runs = value(world.storage.runs.listed)
    assertEquals(runs.size, 1)
    val run = runs.headOption.getOrElse(fail("run"))
    assertEquals(run.row.starter, Some(principal))
    assertEquals(run.row.creator, creator)
    assertEquals(notes.count(_.shown == s"enrichment queued: run ${run.row.id.shown}"), 1)
    assertEquals(notes.count(_.shown == s"enrichment not queued: enrich-source run ${run.row.id.shown} is queued"), 1)
    val off = AutoEnrichment(
      world.sources,
      world.storage.runs,
      dispatch,
      Live.fixed(AutoEnrich.Settings(agents = AutoEnrich.Switch.Off, autoEnrich = AutoEnrich.Switch.On)),
      ServerAnswers(),
      Serial()
    )
    assertEquals(off.stored(Citekey("zqmissing2000_source"), creator)(using grant), Right(None))
    val _ = value(
      world.sources.patch(key, Patch.empty.modify(_.notes).setTo(Some(Source.Notes("Existing notes"))), creator)(using
        grant
      )
    )
    assertEquals(
      value(hook.stored(key, creator)(using grant)).map(_.shown),
      Some("enrichment not queued: it already has notes")
    )
    val blocked = new AutoEnrichment.Dispatch:
      def ready(): Either[Problems, Unit] = Left(Worklist.missing(Worklist.Id(999)))
      def start(citekey: Citekey, by: Creator)(using Granted.LibraryWrite): Either[Problems, AutoEnrichment.Queued] =
        throw AssertionError("a refused preflight cannot enqueue")
    val other = CurrencyWorkflowContract.reply
    val _ = value(
      world.sources.put(other, ApprovalEffectsContract.source.modify(_.notes).setTo(None), creator)(using grant)
    )
    val unavailable = AutoEnrichment(world.sources, world.storage.runs, blocked, settings, ServerAnswers(), Serial())
    assert(value(unavailable.stored(other, creator)(using grant)).exists(_.shown.startsWith("enrichment not queued:")))
    assertEquals(value(world.storage.runs.listed).map(_.row.id), Vector(run.row.id))
