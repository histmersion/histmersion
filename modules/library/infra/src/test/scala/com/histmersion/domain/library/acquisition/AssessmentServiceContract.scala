package com.histmersion
package domain.library.acquisition

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.{Problem, Problems}
import domain.kernel.time.Year
import domain.library.{Citekey, LibraryState}
import domain.library.sources.{Patch, Samples, Source, SourceService}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.util.concurrent.atomic.AtomicInteger

abstract class AssessmentServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState, clock: Clock)(
      use: AssessmentService => Granted.LibraryWrite ?=> A
  ): A = withOwners(seeded, clock)((_, service, _) => use(service))

  protected def withOwners[A](seeded: LibraryState, clock: Clock)(
      use: (SourceService, AssessmentService, SharedTransactor) => Granted.LibraryWrite ?=> A
  ): A

  protected def clock: Clock = Clock.fixed(Instant.parse("2026-12-12T10:15:30.123456Z"), ZoneOffset.UTC)

  protected def library: LibraryState = Samples.only(Samples.tell)

  private def rows: Vector[Retraction] = Retraction.parsed(
    Retraction.Csv(
      "OriginalPaperDOI,RetractionNature,RetractionDate,Reason\n" +
        "10.5555/zq.retracted,Retraction,3/4/2020 0:00,\"+Concerns, about data\"\n" +
        "10.5555/zq.other,Correction,,\n"
    )
  )

  test("the mirror is replaced whole, counted, and read by DOI"):
    withService(library, clock) { service =>
      assertEquals(service.mirrored(), Right(Retraction.Count.of(Vector.empty)))
      assertEquals(service.mirror(rows), Right(Retraction.Count.of(rows)))
      val retracted =
        rows.find(_.notice.date.contains(Assessment.Day.of(LocalDate.of(2020, 3, 4)))).getOrElse(fail("the parsed row"))
      assertEquals(service.noticed(retracted.doi), Right(Vector(retracted.notice)))
      val kept = Vector(retracted)
      assertEquals(service.mirror(kept), Right(Retraction.Count.of(kept)))
      assertEquals(
        rows.filterNot(_.doi == retracted.doi).map(row => service.noticed(row.doi)),
        Vector(Right(Vector.empty[Assessment.Notice]))
      )
    }

  test("a carried retraction flag survives independently of the assessment verdict"):
    withService(library, clock) { service =>
      val record = Assessment.Record(
        Samples.tell.citekey,
        Assessment.Verdict.Current,
        Vector.empty,
        Vector.empty,
        None,
        None,
        Assessment.Flag.Flagged
      )
      val checked = Assessment.Checked.of(clock)
      assertEquals(service.record(record, Creator.unrecorded), Right(checked))
      assertEquals(service.recorded(Samples.tell.citekey), Right(Some(Assessment.Recorded(record, checked))))
    }

  test("a verdict is recorded for a stored source, again over the first, and refused for a missing one"):
    withService(library, clock) { service =>
      val record = Assessment.Record(
        Samples.tell.citekey,
        Assessment.Verdict.Corrected,
        Vector(Assessment.Notice(Some(Assessment.Nature("Correction")), Some(Assessment.Reason("+Error")), None)),
        Vector(Assessment.Update(Some(Assessment.Update.Kind("erratum")), None, None)),
        Some(Work.Count(12)),
        None
      )
      val creator = Creator.Manual(Creator.Part.Unrecorded)
      val checked = Assessment.Checked.of(clock)
      assertEquals(service.record(record, creator), Right(checked))
      assertEquals(service.recorded(Samples.tell.citekey), Right(Some(Assessment.Recorded(record, checked))))
      val again =
        Assessment.Record(Samples.tell.citekey, Assessment.Verdict.Current, Vector.empty, Vector.empty, None, None)
      assertEquals(service.record(again, creator), Right(checked))
      assertEquals(service.recorded(Samples.tell.citekey).map(_.map(_.record)), Right(Some(again)))
      val missing = Citekey("zqnobody1900_y")
      assertEquals(
        service
          .record(
            Assessment.Record(missing, Assessment.Verdict.Current, Vector.empty, Vector.empty, None, None),
            creator
          )
          .left
          .map(_.toVector),
        Left(Vector[Problem](Source.Problem.Missing(missing)))
      )
      assertEquals(service.recorded(missing), Right(None))
    }

  private def settings: Discovery.Settings = Discovery.Settings(
    since = Year(2000L),
    searchLimit = Scholarly.Limit(10),
    followupsLimit = Scholarly.Limit(10),
    largest = Scholarly.Limit(100),
    assessment = Assessment.Settings(Work.Count(10), Work.Count(3), Year(2000L))
  )

  test("reading an assessment writes nothing and publication uses the current status without another upstream read"):
    withOwners(library, clock) { (sources, assessments, shared) =>
      val upstream = Upstream()
      val discovery = Discovery(sources, upstream, assessments, settings)
      val report = discovery.checked(Work.Written.lift.carried(Samples.tell.citekey)).getOrElse(fail("read"))
      assertEquals(assessments.recorded(Samples.tell.citekey), Right(None))
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
      assertEquals(report.checked, None)
      assertEquals(upstream.count, 2)
      val changed = sources
        .patch(
          Samples.tell.citekey,
          Discovery.statusPatch(Source.Status.Foundational),
          Creator.unrecorded
        )
        .getOrElse(fail("concurrent status"))
      val published = shared
        .atomically(
          Assessment
            .Publication(sources, assessments)
            .settle(
              report,
              Discovery.Mode.Apply,
              Assessment.Force.Respect,
              Creator.unrecorded
            )
        )
        .getOrElse(fail("publication"))
      assertEquals(published.kept, Some(Source.Status.Foundational))
      assertEquals(published.applied, None)
      assertEquals(sources.get(Samples.tell.citekey), Right(changed))
      assertEquals(assessments.recorded(Samples.tell.citekey).map(_.map(_.record.verdict)), Right(Some(report.verdict)))
      assertEquals(upstream.count, 2)
    }

  test("a retraction overrides a changed status but a changed DOI refuses before recording"):
    withOwners(library, clock) { (sources, assessments, shared) =>
      val discovery = Discovery(sources, Upstream(), assessments, settings)
      val report = discovery
        .checked(Work.Written.lift.carried(Samples.tell.citekey))
        .getOrElse(fail("read"))
        .modify(_.verdict)
        .setTo(Assessment.Verdict.Retracted)
      val publication = Assessment.Publication(sources, assessments)
      val settled = shared
        .atomically(
          publication.settle(report, Discovery.Mode.Apply, Assessment.Force.Respect, Creator.unrecorded)
        )
        .getOrElse(fail("retraction"))
      assertEquals(settled.applied, Some(Source.Status.Retracted))
      assertEquals(sources.get(Samples.tell.citekey).map(_.status), Right(Source.Status.Retracted))
      val before = assessments.recorded(Samples.tell.citekey)
      val _ = sources
        .patch(
          Samples.tell.citekey,
          Discovery.blank
            .modify(_.metadata)
            .setTo(
              Patch.Metadata.unchanged.modify(_.doi).setTo(Some(Source.Doi("10.1234/changed")))
            ),
          Creator.unrecorded
        )
        .getOrElse(fail("concurrent DOI"))
      assertEquals(
        shared
          .atomically(publication.settle(report, Discovery.Mode.Apply, Assessment.Force.Force, Creator.unrecorded))
          .left
          .map(_.toVector),
        Left(Vector[Problem](Discovery.Problem.Changed(Samples.tell.citekey)))
      )
      assertEquals(assessments.recorded(Samples.tell.citekey).map(_.map(_.checked)), before.map(_.map(_.checked)))
    }

  test("an outer checkpoint failure rolls back the assessment and source status together"):
    withOwners(library, clock) { (sources, assessments, shared) =>
      val report = Discovery(sources, Upstream(), assessments, settings)
        .checked(Work.Written.lift.carried(Samples.tell.citekey))
        .getOrElse(fail("read"))
        .modify(_.verdict)
        .setTo(Assessment.Verdict.Retracted)
      val refused: Problems = NonEmptyVector.one(Discovery.Problem.QueryBlank)
      val result = shared.atomically {
        Assessment
          .Publication(sources, assessments)
          .settle(report, Discovery.Mode.Apply, Assessment.Force.Respect, Creator.unrecorded)
          .flatMap(_ => Left(refused))
      }
      assertEquals(result.left.map(_.toVector), Left(refused.toVector))
      assertEquals(assessments.recorded(Samples.tell.citekey), Right(None))
      assertEquals(sources.get(Samples.tell.citekey), Right(Samples.tell))
    }

  final private class Upstream extends Scholarly:
    private val calls = AtomicInteger()
    def count: Int = calls.get()
    private def unused[A]: Either[Problems, A] = Left(NonEmptyVector.one(Discovery.Problem.QueryBlank))
    def search(asked: Scholarly.Search): Either[Problems, Vector[Work]] = unused
    def work(doi: Work.Doi): Either[Problems, Work] =
      val _ = calls.incrementAndGet()
      Right(Work.empty(doi).modify(_.citedBy).setTo(Some(Work.Count(12))))
    def references(doi: Work.Doi): Either[Problems, Deposited.Listed] = unused
    def updates(doi: Work.Doi): Either[Problems, Vector[Assessment.Update]] =
      val _ = calls.incrementAndGet()
      Right(Vector.empty)
    def citing(work: Work, since: Option[Year], limit: Scholarly.Limit): Either[Problems, Followup.Listed] = unused
    def article(page: Wikirefs.Page): Either[Problems, Wikirefs.Article] = unused
    def retractions(): Either[Problems, Retraction.Csv] = unused
