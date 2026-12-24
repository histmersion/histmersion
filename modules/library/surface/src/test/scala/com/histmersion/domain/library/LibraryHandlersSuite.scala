package com.histmersion
package domain.library

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.operation.Requires
import api.kernel.time.Year as WireYear
import api.library.{Citekey as WireCitekey, LibraryOperations}
import api.library.citations.{Edge as WireEdge, Graph as WireGraph, Neighbor as WireNeighbor, Resolved as WireResolved}
import api.library.findings.Finding as WireFinding
import api.library.formatting.FormatReport
import api.library.sources.{Alias as WireAlias, Passages as WirePassages, Source as WireSource, View as WireView}
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.{Outcome, Problems}
import domain.kernel.time.Year
import domain.library.citations.{Articles, CitationService, Cited, Edge}
import domain.library.findings.FindingService
import domain.library.formatting.{FormatControllers, MarkdownParser}
import domain.library.notes.{NotePublication, SourceNote}
import domain.library.sources.{ArticleMentions, Body, Import, Passages, Source, SourceService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.database.SharedState
import util.identity.{Ids, Origin, Record}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

import java.time.{Clock, Instant, LocalDate, ZoneOffset}
import java.util.Random

final class LibraryHandlersSuite extends FunSuite:
  import LibraryHandlersSuite.*

  private val readers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name)

  private val nobody = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set.empty

  private val writers = new Authorizer.Policy:
    def permits(principal: Principal): Set[Grant.Name] = Set(Grant.LibraryRead.name, Grant.LibraryWrite.name)

  private def put(title: WireSource.Title, period: (Option[WireYear], Option[WireYear])): WireSource.Put =
    WireSource.Put(
      title = title,
      authors = None,
      doi = Some(WireSource.Doi("10.5555/zq.open")),
      year = Some(WireYear(2019L)),
      venue = None,
      status = None,
      topics = None,
      regions = None,
      tags = Some(Vector(WireSource.Tag("roads"))),
      periodStart = period._1,
      periodEnd = period._2,
      summary = None,
      body = Some(WireSource.Scan("# Zqroads\n\nTin went by road.")),
      notes = None,
      citedByCount = None,
      influentialCitations = None,
      provenance = None,
      calibreId = None,
      findings = Some(
        Vector(
          WireFinding.Input(
            claim = WireFinding.Claim("Tin went by road."),
            region = None,
            lon = Some(WireFinding.Degrees(30.5)),
            lat = Some(WireFinding.Degrees(40.25)),
            periodStart = None,
            periodEnd = None,
            periodName = None,
            tags = None,
            confidence = Some(WireFinding.Confidence.Low),
            significance = None
          )
        )
      ),
      edges = None,
      createdBy = None,
      via = None
    )

  test("format reports need library.read; a reader cannot repair"):
    val key = WireCitekey("zqalpha1990_tell")
    val report = handlers(readers).answer(LibraryOperations.LintSource, key, Principal.Local)
    assertEquals(report.map(_.subject), Right(FormatReport.Subject("zqalpha1990_tell")))
    assertEquals(report.map(_.issues), Right(Vector.empty))
    assertEquals(
      outcome(handlers(readers).answer(LibraryOperations.FixSourceFormat, key, Principal.Local)),
      Some(Outcome.Refused)
    )
    assertEquals(
      outcome(handlers(nobody).answer(LibraryOperations.LintSource, key, Principal.Anonymous)),
      Some(Outcome.Refused)
    )

  test("a strict put with a formatting error is refused and writes nothing; a lenient one is written"):
    val citekey = WireCitekey("zqx2000_x")
    val broken =
      put(WireSource.Title("x"), (None, None)).modify(_.notes).setTo(Some(WireSource.Notes("<div> never closed")))
    val answered = handlers(writers)
    val refused =
      answered.answer(
        LibraryOperations.PutSource,
        (citekey, broken, WireSource.Strict(literal = true)),
        Principal.Local
      )
    assert(refused.isLeft, refused.toString)
    assertEquals(
      outcome(
        answered.answer(LibraryOperations.ShowSource, (citekey, WireSource.WithBody(literal = false)), Principal.Local)
      ),
      Some(Outcome.NotFound)
    )
    assertEquals(
      answered
        .answer(LibraryOperations.PutSource, (citekey, broken, WireSource.Strict(literal = false)), Principal.Local)
        .map(_.source.citekey),
      Right(citekey)
    )

  test("a put's edges are trimmed, a blank src is none, a former citekey leads to its source; another src is refused"):
    val citekey = WireCitekey("zqauthor2019_roads")
    def edged(src: Option[WireCitekey]): WireSource.Put =
      put(WireSource.Title("Tin roads of Zqland"), (None, None))
        .modify(_.edges)
        .setTo(
          Some(Vector(WireEdge.Input(dst = WireCitekey(" zqalpha1989_tell "), kind = WireEdge.Kind.Refutes, src = src)))
        )
    val answered = handlers(writers)
    assertEquals(
      outcome(
        answered.answer(
          LibraryOperations.PutSource,
          (citekey, edged(Some(WireCitekey("zqx_other"))), WireSource.Strict(literal = false)),
          Principal.Local
        )
      ),
      Some(Outcome.Usage)
    )
    val written =
      answered.answer(
        LibraryOperations.PutSource,
        (citekey, edged(Some(WireCitekey(" "))), WireSource.Strict(literal = false)),
        Principal.Local
      )
    assertEquals(written.map(_.source.citekey), Right(citekey))
    assertEquals(
      answered
        .answer(LibraryOperations.Neighbors, (citekey, List.empty), Principal.Local)
        .map(_.map(neighbor => (neighbor.direction, neighbor.kind, neighbor.citekey))),
      Right(Vector((WireEdge.Direction.Out, WireEdge.Kind.Refutes, WireEdge.Name("zqalpha1990_tell"))))
    )
    assertEquals(
      answered.answer(LibraryOperations.ResolveEdges, (), Principal.Local).map(_.resolved),
      Right(WireResolved.Count(0))
    )

  test("a rename needs library.write and answers both citekeys, the source and what moved; a bad new one is usage"):
    val asked = WireSource.Rename(WireCitekey("zqalpha1991_walls"), createdBy = None, via = None)
    val tellKey = WireCitekey("zqalpha1990_tell")
    assertEquals(
      outcome(handlers(readers).answer(LibraryOperations.RenameSource, (tellKey, asked), Principal.Local)),
      Some(Outcome.Refused)
    )
    val answered = handlers(writers)
    assertEquals(
      outcome(
        answered
          .answer(
            LibraryOperations.RenameSource,
            (tellKey, WireSource.Rename(WireCitekey("ZQ bad"), createdBy = None, via = None)),
            Principal.Local
          )
      ),
      Some(Outcome.Usage)
    )
    val renamed = answered.answer(LibraryOperations.RenameSource, (tellKey, asked), Principal.Local)
    assertEquals(renamed.map(done => (done.oldCitekey, done.newCitekey)), Right((tellKey, asked.newCitekey)))
    assertEquals(renamed.map(_.source.citekey), Right(asked.newCitekey))
    assertEquals(renamed.map(_.source.ocrMarkdown), Right(None))
    assertEquals(renamed.map(_.counts.edgesPromoted), Right(WireSource.Renamed.Rows(0)))
    assertEquals(
      answered
        .answer(LibraryOperations.ShowSource, (tellKey, WireSource.WithBody(literal = false)), Principal.Local)
        .map(_.source.citekey),
      Right(asked.newCitekey)
    )

  test("a delete by a former citekey is a dry run unless applied; applied, the source is gone and its readers 404"):
    val former = WireCitekey("zqalpha1989_tell")
    val tellKey = WireCitekey("zqalpha1990_tell")
    val dryRun = WireSource.Delete(None)
    assertEquals(
      outcome(handlers(readers).answer(LibraryOperations.DeleteSource, (tellKey, dryRun), Principal.Local)),
      Some(Outcome.Refused)
    )
    val answered = handlers(writers)
    val previewed = answered.answer(LibraryOperations.DeleteSource, (former, dryRun), Principal.Local)
    assertEquals(previewed.map(_.citekey), Right(tellKey))
    assertEquals(previewed.map(_.applied), Right(WireSource.Deletion.Applied(literal = false)))
    assertEquals(previewed.map(_.aliases), Right(Vector(former)))
    assertEquals(
      previewed.map(_.edgesIn),
      Right(
        Vector(
          WireSource.Deletion.Citing(src = WireCitekey("zqbeta2001_cove"), dst = tellKey, kind = WireEdge.Kind.Refutes)
        )
      )
    )
    assertEquals(
      previewed.map(_.counts.map(count => count.part -> count.rows)),
      Right(
        Vector(
          WireSource.Deletion.Part.ParkedOut -> WireSource.Deletion.Rows(1),
          WireSource.Deletion.Part.EdgesIn -> WireSource.Deletion.Rows(1),
          WireSource.Deletion.Part.Chunks -> WireSource.Deletion.Rows(1),
          WireSource.Deletion.Part.Aliases -> WireSource.Deletion.Rows(1)
        )
      )
    )
    assertEquals(
      answered
        .answer(LibraryOperations.ShowSource, (tellKey, WireSource.WithBody(literal = false)), Principal.Local)
        .isRight,
      true
    )
    val applied = answered.answer(
      LibraryOperations.DeleteSource,
      (tellKey, WireSource.Delete(Some(WireSource.Delete.Apply(literal = true)))),
      Principal.Local
    )
    assertEquals(applied.map(_.applied), Right(WireSource.Deletion.Applied(literal = true)))
    assertEquals(
      outcome(
        answered.answer(LibraryOperations.ShowSource, (tellKey, WireSource.WithBody(literal = false)), Principal.Local)
      ),
      Some(Outcome.NotFound)
    )

  test("importing note figures also needs media.write before parsing or publication"):
    val asked = WireSource.Import(
      text = WireSource.Import.Text("---"),
      citekey = None,
      body = None,
      mtime = None,
      force = None,
      figures = Some(
        Vector(
          WireSource.Import.Figure(
            WireSource.Import.Figure.Name("map.png"),
            WireSource.Import.Figure.Base64("AQID")
          )
        )
      ),
      createdBy = None,
      via = None
    )
    assertEquals(
      outcome(handlers(writers).answer(LibraryOperations.ImportSource, asked, Principal.Local)),
      Some(Outcome.Refused)
    )

  test("an import needs library.write; a note is written, skipped when the source changed after it, unless forced"):
    def note(text: String, mtime: Option[Long], force: Boolean): WireSource.Import =
      WireSource.Import(
        text = WireSource.Import.Text.lift.carried(Line.of(text)),
        citekey = None,
        body = Some(WireSource.Scan("# Zqnote\n\u0000Walls.")),
        mtime = mtime.map(millis => WireSource.Import.Mtime.lift.carried(Stamp.of(millis))),
        force = Option.when(force)(WireSource.Import.Force(literal = true)),
        figures = None,
        createdBy = None,
        via = None
      )
    val fresh = note("---zqnote2020_walls", mtime = None, force = false)
    assertEquals(
      outcome(handlers(readers).answer(LibraryOperations.ImportSource, fresh, Principal.Local)),
      Some(Outcome.Refused)
    )
    val answered = handlers(writers)
    val counted = (done: WireSource.Imported) => (done.imported, done.skipped)
    assertEquals(
      answered.answer(LibraryOperations.ImportSource, fresh, Principal.Local).map(counted),
      Right((WireSource.Imported.Count(1), Vector.empty))
    )
    val shown =
      answered.answer(
        LibraryOperations.ShowSource,
        (WireCitekey("zqnote2020_walls"), WireSource.WithBody(literal = true)),
        Principal.Local
      )
    assertEquals(
      shown.map(found => (found.source.title, found.source.status, found.source.ocrMarkdown, found.source.notes)),
      Right(
        (
          WireSource.Title("Imported"),
          WireSource.Status.Current,
          Some(WireSource.Scan("# Zqnote\nWalls.")),
          Some(WireSource.Notes("A note."))
        )
      )
    )
    val older = note("---zqnote2020_walls", mtime = Some(clock.millis - 1L), force = false)
    assertEquals(
      answered.answer(LibraryOperations.ImportSource, older, Principal.Local).map(counted),
      Right((WireSource.Imported.Count(0), Vector(WireCitekey("zqnote2020_walls"))))
    )
    assertEquals(
      answered
        .answer(
          LibraryOperations.ImportSource,
          note("---zqnote2020_walls", Some(clock.millis), force = false),
          Principal.Local
        )
        .map(counted),
      Right((WireSource.Imported.Count(1), Vector.empty))
    )
    assertEquals(
      answered
        .answer(LibraryOperations.ImportSource, note("---zqnote2020_walls", Some(0L), force = true), Principal.Local)
        .map(counted),
      Right((WireSource.Imported.Count(1), Vector.empty))
    )

  test("an import without front matter or citekey is usage; one under a former citekey is a conflict"):
    val answered = handlers(writers)
    def imported(text: String, citekey: Option[WireCitekey]) =
      answered.answer(
        LibraryOperations.ImportSource,
        WireSource.Import(
          text = WireSource.Import.Text.lift.carried(Line.of(text)),
          citekey = citekey,
          body = None,
          mtime = None,
          force = None,
          figures = None,
          createdBy = None,
          via = None
        ),
        Principal.Local
      )
    assertEquals(outcome(imported("no front matter", Some(WireCitekey("zqnote2020_x")))), Some(Outcome.Usage))
    assertEquals(outcome(imported("---", None)), Some(Outcome.Usage))
    assertEquals(outcome(imported("---", Some(WireCitekey("Not A Key")))), Some(Outcome.Usage))
    assertEquals(outcome(imported("---zqalpha1989_tell", None)), Some(Outcome.Conflict))
    assertEquals(
      imported("---", Some(WireCitekey("zqnote2020_named"))).map(_.imported),
      Right(WireSource.Imported.Count(1))
    )

  test("a put needs library.write; a writer's put is answered with the source as stored"):
    val asked = put(WireSource.Title("Tin roads of Zqland"), (Some(WireYear(-1450L)), Some(WireYear(-1200L))))
    val citekey = WireCitekey("zqauthor2019_roads")
    assertEquals(
      outcome(
        handlers(readers)
          .answer(LibraryOperations.PutSource, (citekey, asked, WireSource.Strict(literal = false)), Principal.Local)
      ),
      Some(Outcome.Refused)
    )
    val written = handlers(writers).answer(
      LibraryOperations.PutSource,
      (citekey, asked, WireSource.Strict(literal = false)),
      Principal.Local
    )
    assertEquals(written.map(_.source.title), Right(WireSource.Title("Tin roads of Zqland")))
    assertEquals(written.map(_.source.status), Right(WireSource.Status.Unassessed))
    assertEquals(written.map(_.source.periodStart), Right(Some(WireYear(-1450L))))
    assertEquals(written.map(_.source.tags), Right(Vector(WireSource.Tag("roads"))))
    assertEquals(written.map(_.source.ocrMarkdown), Right(Some(WireSource.Scan("# Zqroads\n\nTin went by road."))))
    assertEquals(
      written.map(_.findings.map(found => (found.claim, found.lat, found.lon, found.confidence))),
      Right(
        Vector(
          (
            WireFinding.Claim("Tin went by road."),
            Some(WireFinding.Degrees(40.25)),
            Some(WireFinding.Degrees(30.5)),
            Some(WireFinding.Confidence.Low)
          )
        )
      )
    )

  test("a put's period needs both ends in order; its citekey must be one"):
    def answered(citekey: WireCitekey, period: (Option[WireYear], Option[WireYear])) =
      outcome(
        handlers(writers)
          .answer(
            LibraryOperations.PutSource,
            (citekey, put(WireSource.Title("x"), period), WireSource.Strict(literal = false)),
            Principal.Local
          )
      )
    assertEquals(answered(WireCitekey("zqx2000_x"), (Some(WireYear(-1200L)), None)), Some(Outcome.Usage))
    assertEquals(
      answered(WireCitekey("zqx2000_x"), (Some(WireYear(-1200L)), Some(WireYear(-1450L)))),
      Some(Outcome.Usage)
    )
    assertEquals(answered(WireCitekey("zqx2000_x"), (Some(WireYear(0L)), Some(WireYear(5L)))), Some(Outcome.Usage))
    assertEquals(answered(WireCitekey("ZQ bad"), (None, None)), Some(Outcome.Usage))

  test("a patch by a former citekey changes the named parts; a stale ifUpdatedAt is a conflict"):
    def patched(edit: WireSource.Patch) =
      handlers(writers).answer(
        LibraryOperations.PatchSource,
        (WireCitekey("zqalpha1989_tell"), edit, WireSource.Strict(literal = false)),
        Principal.Local
      )
    val tags = WireSource.Patch(
      metadata = Some(
        WireSource.Patch.Metadata(
          title = None,
          authors = None,
          year = None,
          venue = None,
          doi = None,
          status = None,
          provenance = None,
          calibreId = None,
          clear = Some(Vector(WireSource.Patch.Field.Doi))
        )
      ),
      summary = Some(WireSource.Summary("Walls, again.")),
      body = None,
      notes = None,
      topics = None,
      regions = None,
      period = None,
      tags = Some(WireSource.Patch.Tags(add = Some(Vector(WireSource.Tag("walls"))), remove = None, replace = None)),
      findings = None,
      edges = None,
      ifUpdatedAt = None,
      createdBy = None,
      via = None
    )
    val written = patched(tags)
    assertEquals(written.map(_.source.citekey), Right(WireCitekey("zqalpha1990_tell")))
    assertEquals(written.map(_.source.doi), Right(None))
    assertEquals(written.map(_.source.summary), Right(Some(WireSource.Summary("Walls, again."))))
    assertEquals(written.map(_.source.tags.contains(WireSource.Tag("walls"))), Right(true))
    assertEquals(
      outcome(
        handlers(writers).answer(
          LibraryOperations.PatchSource,
          (
            WireCitekey("zqalpha1990_tell"),
            tags.modify(_.ifUpdatedAt).setTo(Some(WireSource.At.lift.carried(Moment.at("2026-11-01T00:00:00Z")))),
            WireSource.Strict(literal = false)
          ),
          Principal.Local
        )
      ),
      Some(Outcome.Conflict)
    )

  test("a patch's null clears the period and the regions; a period without null sets them"):
    val blank = WireSource.Patch(
      metadata = None,
      summary = None,
      body = None,
      notes = None,
      topics = None,
      regions = None,
      period = None,
      tags = None,
      findings = None,
      edges = None,
      ifUpdatedAt = None,
      createdBy = None,
      via = None
    )
    val library = handlers(writers)
    def patched(edit: WireSource.Patch) =
      library.answer(
        LibraryOperations.PatchSource,
        (WireCitekey("zqalpha1990_tell"), edit, WireSource.Strict(literal = false)),
        Principal.Local
      )
    val dated = patched(
      blank
        .modify(_.period)
        .setTo(Some(Some(WireSource.Patch.Span(start = WireYear(-1450L), end = WireYear(-1200L)))))
        .modify(_.regions)
        .setTo(Some(Some(Vector(WireSource.Region("Zqland")))))
    )
    assertEquals(
      dated.map(found => (found.source.periodStart, found.source.periodEnd)),
      Right((Some(WireYear(-1450L)), Some(WireYear(-1200L))))
    )
    assertEquals(dated.map(_.source.regions), Right(Vector(WireSource.Region("Zqland"))))
    val kept = patched(blank)
    assertEquals(kept.map(_.source.periodStart), Right(Some(WireYear(-1450L))))
    val cleared = patched(blank.modify(_.period).setTo(Some(None)).modify(_.regions).setTo(Some(None)))
    assertEquals(cleared.map(found => (found.source.periodStart, found.source.periodEnd)), Right((None, None)))
    assertEquals(cleared.map(_.source.regions), Right(Vector.empty))

  test("a patch's null clears a field that may be absent; on a required field it is refused"):
    def patched(edit: WireSource.Patch.Metadata) =
      handlers(writers).answer(
        LibraryOperations.PatchSource,
        (
          WireCitekey("zqalpha1990_tell"),
          WireSource.Patch(
            metadata = Some(edit),
            summary = None,
            body = None,
            notes = None,
            topics = None,
            regions = None,
            period = None,
            tags = None,
            findings = None,
            edges = None,
            ifUpdatedAt = None,
            createdBy = None,
            via = None
          ),
          WireSource.Strict(literal = false)
        ),
        Principal.Local
      )
    val untouched = WireSource.Patch.Metadata(
      title = None,
      authors = None,
      year = None,
      venue = None,
      doi = None,
      status = None,
      provenance = None,
      calibreId = None,
      clear = None
    )
    val written = patched(untouched.modify(_.year).setTo(Some(None)).modify(_.doi).setTo(Some(None)))
    assertEquals(written.map(shown => (shown.source.year, shown.source.doi)), Right((None, None)))
    assertEquals(outcome(patched(untouched.modify(_.title).setTo(Some(None)))), Some(Outcome.Usage))
    assertEquals(outcome(patched(untouched.modify(_.status).setTo(Some(None)))), Some(Outcome.Usage))

  private def handlers(policy: Authorizer.Policy): LibraryHandlers =
    val state = SharedState(
      LibraryState(
        sources = Map(tell.citekey -> tell, cove.citekey -> cove),
        renamed = Map(Citekey("zqalpha1989_tell") -> tell.citekey),
        bodies = Map(tell.citekey -> Body.whole(Body.Text("The walls of Zqtell fell twice."))),
        scans = Map(tell.citekey -> Body.Text("# Zqtell\n\nThe walls of Zqtell fell twice.\n")),
        edges = Vector(
          Edge(
            from = cove.citekey,
            to = tell.citekey,
            kind = Edge.Kind.Refutes,
            creator = Creator.Unattributed(Creator.Surface.Rest),
            created = Some(Edge.Time.lift.carried(Moment.at("2026-12-05T00:33:05.237427Z")))
          )
        ),
        unresolved = Vector(
          Edge.Unresolved(
            from = tell.citekey,
            to = Edge.Name("zq_article"),
            kind = Edge.Kind.References,
            creator = Creator.Unattributed(Creator.Surface.Rest)
          )
        ),
        findings = Vector.empty
      )
    )
    val sources = SourceService.InMemory(
      state,
      SourceService.Site(
        clock = clock,
        passages = limits,
        fullText = Body.Length(12),
        chunk = Body.Length(4000),
        mentions = ArticleMentions.Known(
          Map(
            tell.citekey -> Vector(
              ArticleMentions.Mention(
                slug = ArticleMentions.Slug("zq_article"),
                title = Some(ArticleMentions.Title("Zq walls"))
              )
            )
          )
        ),
        ids = Ids(clock, Random(7)),
        origin = origin
      )
    )
    val formatting = FormatControllers(sources, Articles.none, MarkdownParser.tables)
    val reads = LibraryControllers(
      sources = sources,
      findings = FindingService.InMemory(state, sources),
      citations = CitationService.InMemory(
        state,
        CitationService.Site(
          sources = sources,
          articles = Articles.none,
          depth = Cited.Graph.Depth(2),
          deepest = Cited.Graph.Depth(4)
        )
      ),
      notes = Listing,
      images = new LibraryControllers.Images:
        def absolute(citekey: WireCitekey, markdown: Markdown): Markdown = markdown
    )
    val publication = new NotePublication:
      def publish(source: Import, figures: Vector[WireSource.Import.Figure], creator: Creator)(using
          Granted.LibraryWrite,
          Granted.MediaWrite
      ): Either[Problems, Import.Done] = fail("this fixture has no media publisher")
    LibraryHandlers(
      reads,
      WritingControllers(sources, reads, Listing, formatting, publication),
      formatting,
      Authorizer(policy)
    )

  private def outcome(answer: Either[Problems, ?]): Option[Outcome] = answer.left.toOption.map(_.head.outcome)

  test("a source is shown under its current citekey with its findings; body=false leaves the scan out"):
    def shown(citekey: WireCitekey, body: WireSource.WithBody) =
      handlers(readers).answer(LibraryOperations.ShowSource, (citekey, body), Principal.Local)
    val whole = shown(WireCitekey("zqalpha1989_tell"), WireSource.WithBody(literal = true))
    assertEquals(whole.map(_.source.citekey), Right(WireCitekey("zqalpha1990_tell")))
    assertEquals(whole.map(_.findings), Right(Vector.empty))
    assertEquals(
      whole.map(_.source.ocrMarkdown),
      Right(Some(WireSource.Scan("# Zqtell\n\nThe walls of Zqtell fell twice.\n")))
    )
    assertEquals(
      shown(WireCitekey("zqalpha1990_tell"), WireSource.WithBody(literal = false)).map(_.source.ocrMarkdown),
      Right(None)
    )
    assertEquals(
      outcome(shown(WireCitekey("zqnone2000_x"), WireSource.WithBody(literal = true))),
      Some(Outcome.NotFound)
    )

  private def viewed(
      citekey: WireCitekey,
      scope: WireView.FullText,
      section: Option[WireView.Section],
      offset: Option[WireView.Offset]
  ): Either[Problems, String] =
    handlers(readers)
      .answer(LibraryOperations.ShowView, (citekey, scope, section, None, offset, None), Principal.Local)
      .map(_.shown)

  test("the view of a former citekey is the current source's record, its scan and the articles mentioning it"):
    val whole = viewed(WireCitekey("zqalpha1989_tell"), WireView.FullText(literal = true), None, None)
    assert(whole.exists(_.startsWith("# The walls of Zqtell\n\n_1990 · contested_")), whole)
    assert(
      whole.exists(
        _.endsWith(
          "\n\n---\n\n# Zqtell\n\nThe walls of Zqtell fell twice.\n\n## Mentioned in articles (1)\n" +
            "- [Zq walls](/article/zq_article)"
        )
      ),
      whole
    )
    assertEquals(
      outcome(viewed(WireCitekey("zqnone2000_x"), WireView.FullText(literal = false), None, None)),
      Some(Outcome.NotFound)
    )

  test("the view's body is sliced from an offset to the cap the setting gives, saying where to read on"):
    assertEquals(
      viewed(
        WireCitekey("zqalpha1990_tell"),
        WireView.FullText(literal = false),
        Some(WireView.Section.Body),
        Some(WireView.Offset(4))
      ),
      Right("walls of Zqt\n\n_…15 more chars — pass offset=16_")
    )
    assertEquals(
      viewed(WireCitekey("zqalpha1990_tell"), WireView.FullText(literal = false), Some(WireView.Section.Toc), None),
      Right("_(no headings in body)_")
    )

  test("the neighbors list a source citing this one, created to the second, then a name no source or article holds"):
    assertEquals(
      handlers(readers).answer(LibraryOperations.Neighbors, (WireCitekey("zqalpha1990_tell"), Nil), Principal.Local),
      Right(
        Vector(
          WireNeighbor(
            direction = WireEdge.Direction.In,
            kind = WireEdge.Kind.Refutes,
            citekey = WireEdge.Name("zqbeta2001_cove"),
            title = Some(WireNeighbor.Title("The Harbour at Zqcove")),
            status = Some(WireSource.Status.Current),
            target = WireNeighbor.Target.Source,
            creator = Some(unattributed),
            createdAt = Some(WireNeighbor.At.lift.carried(Moment.at("2026-12-05T00:33:05Z")))
          ),
          WireNeighbor(
            direction = WireEdge.Direction.Out,
            kind = WireEdge.Kind.References,
            citekey = WireEdge.Name("zq_article"),
            title = None,
            status = None,
            target = WireNeighbor.Target.Unresolved,
            creator = Some(unattributed),
            createdAt = None
          )
        )
      )
    )

  test("the neighbors of a former citekey are those of the source under its current one, filtered by kind"):
    assertEquals(
      handlers(readers)
        .answer(
          LibraryOperations.Neighbors,
          (WireCitekey("zqalpha1989_tell"), List(WireEdge.Kind.References)),
          Principal.Local
        )
        .map(_.map(_.citekey)),
      Right(Vector(WireEdge.Name("zq_article")))
    )

  test("the graph walks the setting's depth when none is asked and links the two sources"):
    assertEquals(
      handlers(readers).answer(LibraryOperations.ShowGraph, (WireCitekey("zqalpha1990_tell"), None), Principal.Local),
      Right(
        WireGraph(
          root = WireCitekey("zqalpha1990_tell"),
          depth = WireGraph.Depth(2),
          nodes = Vector(
            WireGraph.Node(
              id = WireCitekey("zqalpha1990_tell"),
              title = Some(WireSource.Title("The walls of Zqtell")),
              year = Some(WireYear(1990L)),
              status = Some(WireSource.Status.Contested),
              depth = WireGraph.Depth(0)
            ),
            WireGraph.Node(
              id = WireCitekey("zqbeta2001_cove"),
              title = Some(WireSource.Title("The Harbour at Zqcove")),
              year = Some(WireYear(2001L)),
              status = Some(WireSource.Status.Current),
              depth = WireGraph.Depth(1)
            )
          ),
          links = Vector(
            WireGraph.Link(
              source = WireCitekey("zqbeta2001_cove"),
              target = WireCitekey("zqalpha1990_tell"),
              kind = WireEdge.Kind.Refutes
            )
          )
        )
      )
    )

  test("the contradictions count their rows; each disagreeing edge is listed from both of its sources"):
    val answered =
      handlers(readers).answer(LibraryOperations.ShowContradictions, (None, None), Principal.Local).toOption.get
    assertEquals(answered.total.toString, answered.rows.size.toString)
    assertEquals(
      answered.rows.map(row => (row.citekey, row.direction, row.otherCitekey)).toSet,
      Set[(WireCitekey, Option[WireEdge.Direction], Option[WireCitekey])](
        (WireCitekey("zqalpha1990_tell"), Some(WireEdge.Direction.In), Some(WireCitekey("zqbeta2001_cove"))),
        (WireCitekey("zqbeta2001_cove"), Some(WireEdge.Direction.Out), Some(WireCitekey("zqalpha1990_tell")))
      )
    )

  test("every operation is refused for the permission its wire declaration requires"):
    def refusedFor[I, O](declared: LibraryOperations[I, O] & Requires[?], input: I): Unit =
      assertEquals(
        handlers(nobody).answer(declared, input, Principal.Anonymous).left.map(_.toVector),
        Left(Vector(Grant.Problem.NotPermitted(Principal.Anonymous, Grant.Name.lift.rewrapped(declared.permission))))
      )
    val tellKey = WireCitekey("zqalpha1990_tell")
    refusedFor(LibraryOperations.ShowView, (tellKey, WireView.FullText(literal = false), None, None, None, None))
    refusedFor(
      LibraryOperations.ShowPassages,
      (tellKey, WirePassages.Query("walls"), WirePassages.Regex(literal = false), None, None)
    )
    refusedFor(LibraryOperations.ExportSource, tellKey)
    refusedFor(LibraryOperations.Citekeys, ())
    refusedFor(LibraryOperations.Aliases, ())
    refusedFor(LibraryOperations.Neighbors, (tellKey, Nil))
    refusedFor(LibraryOperations.ShowGraph, (tellKey, None))
    refusedFor(LibraryOperations.ShowContradictions, (None, None))

  test("a passage is found in the body, its match spanned, a literal query answered as no regex"):
    val answered = handlers(readers)
      .answer(
        LibraryOperations.ShowPassages,
        (WireCitekey("zqalpha1990_tell"), WirePassages.Query("walls"), WirePassages.Regex(literal = false), None, None),
        Principal.Local
      )
      .toOption
      .get
    assertEquals(
      (answered.regex, answered.capped, answered.passages.map(_.matches)),
      (
        WirePassages.Regex(literal = false),
        WirePassages.Capped(literal = false),
        Vector(Vector(WirePassages.Span(WirePassages.Units(4), WirePassages.Units(9))))
      )
    )

  test("a view's asked heading and length reach the read"):
    def read(heading: Option[WireView.Heading], chars: Option[WireView.Length]) = handlers(readers)
      .answer(
        LibraryOperations.ShowView,
        (
          WireCitekey("zqalpha1990_tell"),
          WireView.FullText(literal = false),
          Some(WireView.Section.Body),
          heading,
          Some(WireView.Offset(4)),
          chars
        ),
        Principal.Local
      )
      .map(_.shown)
    val plain = read(heading = None, chars = None)
    assert(plain.isRight, plain.toString)
    assertNotEquals(read(heading = None, chars = Some(WireView.Length(3))), plain)
    assertNotEquals(read(heading = Some(WireView.Heading("Nowhere")), chars = None), plain)

  test("a passage's asked count and regex reach the search"):
    def found(query: WirePassages.Query, regex: WirePassages.Regex, limit: Option[WirePassages.Count]) = handlers(
      readers
    )
      .answer(
        LibraryOperations.ShowPassages,
        (
          WireCitekey("zqalpha1990_tell"),
          query,
          regex,
          limit,
          Some(WirePassages.Units(1))
        ),
        Principal.Local
      )
      .map(_.passages.size)
    val literal = WirePassages.Regex(literal = false)
    val pattern = WirePassages.Regex(literal = true)
    val all = found(WirePassages.Query("l"), literal, None)
    assert(all.exists(_ > 1), all.toString)
    assertEquals(found(WirePassages.Query("l"), literal, Some(WirePassages.Count(1))), Right(1))
    assertEquals(found(WirePassages.Query("w.lls"), pattern, None), Right(1))
    assertEquals(found(WirePassages.Query("w.lls"), literal, None), Right(0))

  test("the graph walks the asked depth"):
    val shallow = handlers(readers)
      .answer(LibraryOperations.ShowGraph, (WireCitekey("zqalpha1990_tell"), Some(WireGraph.Depth(0))), Principal.Local)
    assertEquals(shallow.map(_.depth), Right(WireGraph.Depth(0)))
    assertEquals(shallow.map(_.nodes.map(_.id)), Right(Vector(WireCitekey("zqalpha1990_tell"))))

  test("the contradictions are narrowed to the asked source and to the asked year"):
    def rows(about: Option[WireCitekey], since: Option[WireYear]) = handlers(readers)
      .answer(LibraryOperations.ShowContradictions, (about, since), Principal.Local)
      .map(_.rows.map(row => (row.citekey, row.otherCitekey)).toSet)
    val all = rows(None, None)
    assertEquals(all.map(_.size), Right(2))
    val about = rows(Some(WireCitekey("zqalpha1990_tell")), None)
    assert(about.exists(found => found.nonEmpty && found.size < 2 && all.exists(found.subsetOf)), about.toString)
    assertEquals(rows(None, Some(WireYear(3000L))), Right(Set.empty))

  test("a passage's asked context reaches the search"):
    def asked(limit: Option[WirePassages.Count], context: Option[WirePassages.Units]) = handlers(readers)
      .answer(
        LibraryOperations.ShowPassages,
        (
          WireCitekey("zqalpha1990_tell"),
          WirePassages.Query("walls"),
          WirePassages.Regex(literal = false),
          limit,
          context
        ),
        Principal.Local
      )
      .map(_.passages.map(_.text.toString.length))
    val wide = asked(limit = None, context = None)
    val narrow = asked(limit = None, context = Some(WirePassages.Units(1)))
    assert(wide.exists(_.nonEmpty), wide.toString)
    assert(
      narrow.exists(lengths => lengths.nonEmpty && lengths.sum < wide.toOption.get.sum),
      narrow.toString + " is not narrower than " + wide.toString
    )
  test("the citekeys are listed in byte order and the aliases name their current citekey"):
    val answering = handlers(readers)
    assertEquals(
      answering.answer(LibraryOperations.Citekeys, (), Principal.Local),
      Right(Vector(WireCitekey("zqalpha1990_tell"), WireCitekey("zqbeta2001_cove")))
    )
    assertEquals(
      answering.answer(LibraryOperations.Aliases, (), Principal.Local),
      Right(Vector(WireAlias(alias = WireCitekey("zqalpha1989_tell"), citekey = WireCitekey("zqalpha1990_tell"))))
    )

  test("a citekey no source holds draws an empty graph and has no passages; one the library cannot hold is usage"):
    val answering = handlers(readers)
    assertEquals(
      outcome(answering.answer(LibraryOperations.ShowGraph, (WireCitekey("zqnone2000_gone"), None), Principal.Local)),
      None
    )
    assertEquals(
      outcome(
        answering.answer(
          LibraryOperations.ShowPassages,
          (
            WireCitekey("zqnone2000_gone"),
            WirePassages.Query("walls"),
            WirePassages.Regex(literal = false),
            None,
            None
          ),
          Principal.Local
        )
      ),
      Some(Outcome.NotFound)
    )
    assertEquals(
      outcome(answering.answer(LibraryOperations.Neighbors, (WireCitekey("Not A Key"), Nil), Principal.Local)),
      Some(Outcome.Usage)
    )

  test("a former citekey exports the current source's note, as the format writes it; a missing source is not found"):
    val answering = handlers(readers)
    assertEquals(
      answering
        .answer(LibraryOperations.ExportSource, WireCitekey("zqalpha1989_tell"), Principal.Local)
        .map(_.shown),
      Right("zqalpha1990_tell, superseded by none")
    )
    assertEquals(
      outcome(answering.answer(LibraryOperations.ExportSource, WireCitekey("zqnone2000_gone"), Principal.Local)),
      Some(Outcome.NotFound)
    )

  test("a principal without library.read is refused every library read"):
    assertEquals(
      outcome(handlers(nobody).answer(LibraryOperations.Citekeys, (), Principal.Local)),
      Some(Outcome.Refused)
    )

object LibraryHandlersSuite:
  object Listing extends SourceNote.Format:
    def written(note: SourceNote): SourceNote.Text =
      val superseding = note.supersededBy.fold("none")(_.shown)
      SourceNote.Text.lift.carried(Line.of(s"${note.source.citekey.shown}, superseded by $superseding"))

    def read(text: SourceNote.Text): Option[SourceNote.Read] =
      Option.when(text.shown.startsWith("---"))(
        SourceNote.Read(
          citekey = Some(SourceNote.Read.Name.lift.carried(Line.of(text.shown.drop(3).trim))).flatMap(_.present),
          title = Some(Source.Title("Imported")),
          authors = Vector.empty,
          doi = None,
          year = Some(SourceNote.Read.Number(2020L)),
          venue = None,
          provenance = None,
          calibre = None,
          status = Some(Source.Status.Current),
          supersededBy = None,
          relations = Vector.empty,
          topics = Vector.empty,
          regions = Vector.empty,
          tags = Vector.empty,
          period = SourceNote.Read.Span(start = None, end = None),
          citedBy = None,
          influential = None,
          summary = None,
          findings = Vector.empty,
          body = Some(Source.Notes("A note."))
        )
      )

  object Line extends Newtype[String, Pure]:
    def of(text: String): T = carry(text)
  object Stamp extends Newtype[Long, Pure]:
    def of(millis: Long): T = carry(millis)
  object Moment extends Newtype[Instant, Pure]:
    def at(text: String): T = carry(Instant.parse(text))

  object Day extends Newtype[LocalDate, Pure]:
    def of(text: String): T = carry(LocalDate.parse(text))

  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:00:00Z"), ZoneOffset.UTC)

  def limits: Passages.Limits = Passages.Limits(
    shown = Passages.Count(10),
    maxShown = Passages.Count(50),
    context = Body.Length(600),
    maxContext = Body.Length(3000),
    maxMatches = Passages.Count(10000),
    time = Passages.Millis(2000L)
  )

  def unattributed: Creation =
    Creation(Creation.Kind.Unattributed, Some(Creation.Surface.Rest), None, None, None, None)

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T09:00:00Z"), Id.Random(high = 1L, low = 2L))

  def source(citekey: Citekey, title: Source.Title, year: Year, status: Source.Status, low: Long): Source = Source(
    citekey = citekey,
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:00:01Z"), Id.Random(high = 3L, low = low)),
    title = title,
    authors = Vector.empty,
    doi = None,
    year = Some(year),
    venue = None,
    status = status,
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
    added = Source.Added.lift.carried(Day.of("2026-11-30")),
    updated = Source.Time.lift.carried(Moment.at("2026-12-01T10:15:30Z")),
    creator = Creator.Manual(Creator.Part.Known(Creator.Surface.Cli)),
    origin = origin
  )

  def tell: Source =
    source(Citekey("zqalpha1990_tell"), Source.Title("The walls of Zqtell"), Year(1990L), Source.Status.Contested, 4L)

  def cove: Source =
    source(Citekey("zqbeta2001_cove"), Source.Title("The Harbour at Zqcove"), Year(2001L), Source.Status.Current, 5L)
