package com.histmersion.domain.library.sources

import com.histmersion.domain.kernel.creator.Creator
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.time.{Period, Year}
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.library.citations.Edge
import com.histmersion.util.identity.{Origin, Record}
import com.histmersion.util.nonempty.NonEmptyVector
import hearth.kindlings.optics.syntax.*
import java.time.{Clock, Instant, ZoneOffset}
import munit.FunSuite

final class PatchSuite extends FunSuite:
  private def clock(text: String): Clock = Clock.fixed(Instant.parse(text), ZoneOffset.UTC)

  private def stored: Source.Time = Source.Time.of(clock("2026-12-01T08:00:00.123456Z"))
  private def now: Source.Time = Source.Time.of(clock("2026-12-05T10:00:00Z"))

  private def tell: Source = Source(
    citekey = Citekey("zqalpha1990_tell"),
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = 4L)),
    title = Source.Title("The walls of Zqtell"),
    authors = Vector(Source.Author("Zqauthor, Ann")),
    doi = Some(Source.Doi("10.1234/zq.1990")),
    year = Some(Year(1990L)),
    venue = Some(Source.Venue("Journal of Zq Studies")),
    status = Source.Status.Current,
    topics = Vector(Source.Topic("walls")),
    regions = Vector(Source.Region("Zqland")),
    tags = Vector(Source.Tag("bronze"), Source.Tag("walls")),
    period = Period.from(start = Year(-1450L), end = Year(-1200L)).toOption,
    citedBy = Some(Source.Count(12)),
    influential = None,
    summary = Some(Source.Summary("A tell and its walls.")),
    notes = Some(Source.Notes("Read twice.")),
    provenance = Some(Source.Provenance("oa")),
    calibre = Some(Source.CalibreId("77")),
    sha256 = None,
    licence = None,
    added = Source.Added.of(clock("2026-12-01T08:00:00Z")),
    updated = stored,
    creator = Creator.Manual(Creator.Part.Unrecorded),
    origin = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))
  )

  private def nothing: Patch = Patch(
    metadata = Patch.Metadata.unchanged,
    summary = None,
    body = None,
    notes = None,
    topics = None,
    regions = None,
    period = Patch.Edit.Kept,
    tags = None,
    findings = None,
    edges = None,
    expected = None
  )

  private def metadata(edit: Patch.Metadata): Patch = Patch(
    metadata = edit,
    summary = None,
    body = None,
    notes = None,
    topics = None,
    regions = None,
    period = Patch.Edit.Kept,
    tags = None,
    findings = None,
    edges = None,
    expected = None
  )

  test("an empty patch keeps every field and stamps the time"):
    val patched = nothing.applied(tell, Set.empty, now)
    assertEquals(patched.map(_.updated), Right(now))
    assertEquals(patched.map(_.title), Right(tell.title))
    assertEquals(patched.map(_.tags), Right(tell.tags))
    assertEquals(patched.map(_.calibre), Right(tell.calibre))

  test("the stored time asked for is the stored one: the patch applies"):
    val asked = Patch(
      metadata = Patch.Metadata.unchanged,
      summary = Some(Source.Summary("Walls, again.")),
      body = None,
      notes = None,
      topics = None,
      regions = None,
      period = Patch.Edit.Kept,
      tags = None,
      findings = None,
      edges = None,
      expected = Some(stored)
    )
    assertEquals(asked.applied(tell, Set.empty, now).map(_.summary), Right(Some(Source.Summary("Walls, again."))))

  test("another time asked for is stale: refused, naming the source and the time asked"):
    val earlier = Source.Time.of(clock("2026-11-30T08:00:00Z"))
    val asked = Patch(
      metadata = Patch.Metadata.unchanged,
      summary = None,
      body = None,
      notes = None,
      topics = None,
      regions = None,
      period = Patch.Edit.Kept,
      tags = None,
      findings = None,
      edges = None,
      expected = Some(earlier)
    )
    assertEquals(
      asked.applied(tell, Set.empty, now),
      Left(NonEmptyVector.one(Patch.Problem.Stale(tell.citekey, earlier)))
    )

  test("a field cleared and set at once is refused, naming every such field"):
    val both = Patch.Metadata.unchanged
    val asked = metadata(
      Patch.Metadata(
        title = None,
        authors = None,
        year = Some(Year(1991L)),
        venue = None,
        doi = Some(Source.Doi("10.1/x")),
        status = None,
        provenance = None,
        calibre = None,
        clear = Set(Patch.Field.Year, Patch.Field.Doi, Patch.Field.Venue)
      )
    )
    assertEquals(both.clear, Set.empty)
    assertEquals(
      asked.applied(tell, Set.empty, now),
      Left(NonEmptyVector.one(Patch.Problem.ClearedAndSet(NonEmptyVector.of(Patch.Field.Year, Patch.Field.Doi))))
    )

  test("a cleared field is gone, the rest kept"):
    val asked = metadata(
      Patch.Metadata(
        title = None,
        authors = None,
        year = None,
        venue = None,
        doi = None,
        status = None,
        provenance = None,
        calibre = None,
        clear = Set(Patch.Field.Year, Patch.Field.Venue, Patch.Field.Doi, Patch.Field.Provenance, Patch.Field.Calibre)
      )
    )
    val patched = asked.applied(tell, Set.empty, now)
    assertEquals(patched.map(_.year), Right(None))
    assertEquals(patched.map(_.venue), Right(None))
    assertEquals(patched.map(_.doi), Right(None))
    assertEquals(patched.map(_.provenance), Right(None))
    assertEquals(patched.map(_.calibre), Right(None))
    assertEquals(patched.map(_.title), Right(tell.title))

  test("a blank DOI or venue clears it; a Calibre id is kept trimmed"):
    val asked = metadata(
      Patch.Metadata(
        title = Some(Source.Title("Walls")),
        authors = Some(Vector(Source.Author("Zqother, Cy"))),
        year = Some(Year(-450L)),
        venue = Some(Source.Venue("  ")),
        doi = Some(Source.Doi("")),
        status = Some(Source.Status.Contested),
        provenance = Some(Source.Provenance("calibre")),
        calibre = Some(Source.CalibreId(" 1805 ")),
        clear = Set.empty
      )
    )
    val patched = asked.applied(tell, Set.empty, now)
    assertEquals(patched.map(_.title), Right(Source.Title("Walls")))
    assertEquals(patched.map(_.authors), Right(Vector(Source.Author("Zqother, Cy"))))
    assertEquals(patched.map(_.year), Right(Some(Year(-450L))))
    assertEquals(patched.map(_.venue), Right(None))
    assertEquals(patched.map(_.doi), Right(None))
    assertEquals(patched.map(_.status), Right(Source.Status.Contested))
    assertEquals(patched.map(_.provenance), Right(Some(Source.Provenance("calibre"))))
    assertEquals(patched.map(_.calibre), Right(Some(Source.CalibreId("1805"))))

  test("a Calibre id that is not a number is refused"):
    val asked = metadata(
      Patch.Metadata(
        title = None,
        authors = None,
        year = None,
        venue = None,
        doi = None,
        status = None,
        provenance = None,
        calibre = Some(Source.CalibreId("12a")),
        clear = Set.empty
      )
    )
    assertEquals(
      asked.applied(tell, Set.empty, now),
      Left(NonEmptyVector.one(Patch.Problem.CalibreNotNumeric(Source.CalibreId("12a"))))
    )

  private def superseded: Patch = metadata(
    Patch.Metadata(
      title = None,
      authors = None,
      year = None,
      venue = None,
      doi = None,
      status = Some(Source.Status.Superseded),
      provenance = None,
      calibre = None,
      clear = Set.empty
    )
  )

  test("superseded needs a superseded_by edge from the source"):
    assertEquals(
      superseded.applied(tell, Set(Edge.Kind.Supersedes, Edge.Kind.Cites), now),
      Left(NonEmptyVector.one(Patch.Problem.SupersededUnlinked(tell.citekey)))
    )
    assertEquals(
      superseded.applied(tell, Set(Edge.Kind.SupersededBy), now).map(_.status),
      Right(Source.Status.Superseded)
    )

  test("a source stored as superseded without the edge refuses any patch, as master did"):
    val stale = superseded.applied(tell, Set(Edge.Kind.SupersededBy), now)
    assertEquals(
      stale.flatMap(source => nothing.applied(source, Set.empty, now)).left.map(_.head),
      Left(Patch.Problem.SupersededUnlinked(tell.citekey))
    )

  private def linked: Vector[Edge.Outgoing] = Vector(
    Edge.Outgoing(Edge.Name("zqbeta2001_cove"), Edge.Kind.References),
    Edge.Outgoing(Edge.Name("zqgamma1975_kings"), Edge.Kind.SupersededBy)
  )

  private def edged(add: Vector[Edge.Input], remove: Vector[Edge.Input]): Patch =
    superseded.modify(_.edges).setTo(Some(Patch.Edges(add = add, remove = remove)))

  test("a patch's edges remove and add outgoing ones; superseded is checked against the edges it leaves"):
    val removed = Edge.Input(to = Edge.Name("zqgamma1975_kings"), kind = Edge.Kind.SupersededBy, from = None)
    val added = Edge.Input(to = Edge.Name("zq_article"), kind = Edge.Kind.Cites, from = None)
    assertEquals(
      nothing.written(tell, linked, tell.citekey, now).map(_.outgoing),
      Right(linked)
    )
    assertEquals(
      edged(add = Vector(added), remove = Vector.empty).written(tell, linked, tell.citekey, now).map(_.outgoing),
      Right(linked :+ Edge.Outgoing(Edge.Name("zq_article"), Edge.Kind.Cites))
    )
    assertEquals(
      edged(add = Vector(added), remove = Vector(removed)).written(tell, linked, tell.citekey, now).left.map(_.head),
      Left(Patch.Problem.SupersededUnlinked(tell.citekey))
    )

  test("a patch's edge may name as src the citekey the patch was asked under; another src or a self-edge is refused"):
    val walls = Citekey("zqalpha1989_walls")
    val named = Edge.Input(to = Edge.Name("zq_article"), kind = Edge.Kind.Cites, from = Some(Edge.Name.of(walls)))
    assertEquals(
      edged(add = Vector(named), remove = Vector.empty).written(tell, linked, walls, now).map(_.outgoing.size),
      Right(3)
    )
    assertEquals(
      edged(add = Vector(named), remove = Vector.empty).written(tell, linked, tell.citekey, now).left.map(_.head),
      Left(
        Edge.Problem.StoredOn(
          from = Edge.Name.of(walls),
          to = Edge.Name("zq_article"),
          kind = Edge.Kind.Cites,
          part = Edge.Part.Added
        )
      )
    )
    val itself = Edge.Input(to = Edge.Name.of(tell.citekey), kind = Edge.Kind.Cites, from = None)
    assertEquals(
      edged(add = Vector(itself), remove = Vector.empty).written(tell, linked, tell.citekey, now).left.map(_.head),
      Left(Edge.Problem.ToItself(tell.citekey))
    )

  test("the text fields and lists replace what they name; the period too"):
    val span = Period.from(start = Year(-3000L), end = Year(-2000L)).toOption
    val asked = Patch(
      metadata = Patch.Metadata.unchanged,
      summary = Some(Source.Summary("New.")),
      body = None,
      notes = Some(Source.Notes("Newer.")),
      topics = Some(Vector.empty),
      regions = Some(Vector(Source.Region("Zqcove"))),
      period = span.fold[Patch.Edit[Period]](Patch.Edit.Kept)(Patch.Edit.Replaced(_)),
      tags = None,
      findings = None,
      edges = None,
      expected = None
    )
    val patched = asked.applied(tell, Set.empty, now)
    assertEquals(patched.map(_.summary), Right(Some(Source.Summary("New."))))
    assertEquals(patched.map(_.notes), Right(Some(Source.Notes("Newer."))))
    assertEquals(patched.map(_.topics), Right(Vector.empty))
    assertEquals(patched.map(_.regions), Right(Vector(Source.Region("Zqcove"))))
    assertEquals(patched.map(_.period), Right(span))

  test("a cleared period leaves the source undated; an empty list of regions leaves it with none"):
    val asked = nothing.modify(_.period).setTo(Patch.Edit.Cleared).modify(_.regions).setTo(Some(Vector.empty))
    val patched = asked.applied(tell, Set.empty, now)
    assert(tell.period.isDefined)
    assertEquals(patched.map(_.period), Right(None))
    assertEquals(patched.map(_.regions), Right(Vector.empty))
    assertEquals(nothing.applied(tell, Set.empty, now).map(_.period), Right(tell.period))

  test("an edit keeps, replaces or clears what it is applied to"):
    assertEquals(Patch.Edit.Kept.applied(Some(Year(5L))), Some(Year(5L)))
    assertEquals(Patch.Edit.Kept.applied(Option.empty[Year]), None)
    assertEquals(Patch.Edit.Replaced(Year(7L)).applied(Some(Year(5L))), Some(Year(7L)))
    assertEquals(Patch.Edit.Replaced(Year(7L)).applied(None), Some(Year(7L)))
    assertEquals(Patch.Edit.Cleared.applied(Some(Year(5L))), None)

  test("tags: replace, then remove, then add what is not removed, once each"):
    val tags = Patch.Tags(
      add = Vector(Source.Tag("tin"), Source.Tag("gold"), Source.Tag("tin")),
      remove = Vector(Source.Tag("gold"), Source.Tag("walls")),
      replace = None
    )
    assertEquals(tags.applied(tell.tags), Vector(Source.Tag("bronze"), Source.Tag("tin")))
    val replaced = Patch.Tags(
      add = Vector(Source.Tag("copper")),
      remove = Vector.empty,
      replace = Some(Vector(Source.Tag("tin"), Source.Tag("copper")))
    )
    assertEquals(replaced.applied(tell.tags), Vector(Source.Tag("tin"), Source.Tag("copper")))
