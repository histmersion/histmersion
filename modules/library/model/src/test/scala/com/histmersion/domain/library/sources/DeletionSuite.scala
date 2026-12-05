package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.problem.Problem
import com.histmersion.domain.library.Citekey
import com.histmersion.util.identity.{Origin, Record}
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class DeletionSuite extends FunSuite:
  private def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T09:00:00Z"), ZoneOffset.UTC)

  private def source: Source = Source(
    citekey = Citekey("zqeps1999_cited"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("A Cited Survey"),
    authors = Vector.empty,
    doi = None,
    year = None,
    venue = None,
    status = Source.Status.Current,
    topics = Vector.empty,
    regions = Vector.empty,
    tags = Vector.empty,
    period = None,
    citedBy = None,
    influential = None,
    summary = None,
    notes = None,
    provenance = None,
    calibre = None,
    sha256 = None,
    licence = None,
    added = Source.Added.of(clock),
    updated = Source.Time.of(clock),
    creator = Creator.Unknown(job = None),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))
  )

  private def blocker(kind: Deletion.Kind, id: Deletion.Id): Deletion.Blocker =
    Deletion.Blocker(kind = kind, id = id, title = None)

  private def deletion(report: Deletion.Report): Deletion =
    Deletion(
      source = source,
      mode = Deletion.Mode.Apply,
      aliases = Vector.empty,
      edgesIn = Vector.empty,
      report = report
    )

  test("a delete nothing refers to is not refused; one with blockers is refused once per kind, with its count"):
    assertEquals(deletion(Deletion.Report.none).refusal, None)
    val blocked = Deletion.Report.none.and(
      Deletion.Report(
        blockers = Vector(
          blocker(Deletion.Kind.Event, Deletion.Id("zq_siege")),
          blocker(Deletion.Kind.Article, Deletion.Id("zq_article")),
          blocker(Deletion.Kind.Article, Deletion.Id("zq_other"))
        ),
        counts = Vector.empty,
        coverage = Vector.empty,
        mentions = Vector.empty
      )
    )
    assertEquals(
      deletion(blocked).refusal.map(_.toVector),
      Some(
        Vector[Problem](
          Deletion.Problem.Referenced(source.citekey, Deletion.Kind.Article, Deletion.Rows(2)),
          Deletion.Problem.Referenced(source.citekey, Deletion.Kind.Event, Deletion.Rows(1))
        )
      )
    )

  test("the library's own counts leave out the parts with no rows; a referrer's counts join them in the parts' order"):
    val own = Deletion.Report.counted(
      Vector(
        Deletion.Count(Deletion.Part.Chunks, Deletion.Rows(1)),
        Deletion.Count(Deletion.Part.Findings, Deletion.Rows(0)),
        Deletion.Count(Deletion.Part.EdgesOut, Deletion.Rows(1))
      )
    )
    val joined = own.and(
      Deletion.Report(
        blockers = Vector.empty,
        counts = Vector(Deletion.Count(Deletion.Part.AssetLinksTo, Deletion.Rows(2))),
        coverage = Vector(Deletion.Coverage("zq_article")),
        mentions = Vector.empty
      )
    )
    assertEquals(
      joined.counts.map(_.part),
      Vector(Deletion.Part.EdgesOut, Deletion.Part.Chunks, Deletion.Part.AssetLinksTo)
    )
    assertEquals(joined.coverage, Vector(Deletion.Coverage("zq_article")))
