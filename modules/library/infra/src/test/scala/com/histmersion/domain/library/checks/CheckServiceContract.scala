package com.histmersion.domain.library.checks

import com.histmersion.domain.kernel.grant.Granted
import com.histmersion.domain.kernel.principal.Principal
import com.histmersion.domain.kernel.time.Year
import com.histmersion.domain.library.{Citekey, LibraryState}
import com.histmersion.domain.library.checks.CheckSamples.*
import com.histmersion.domain.library.checks.Check.{Detail, Item, Rule}
import com.histmersion.domain.library.citations.Edge
import com.histmersion.domain.library.findings.Finding
import com.histmersion.domain.library.formatting.Format
import com.histmersion.domain.library.sources.{Body, Source, SourceService}
import munit.{Assertions, FunSuite}

abstract class CheckServiceContract extends FunSuite:
  protected def withService[A](seeded: LibraryState, budget: Check.Budget)(
      use: (CheckService, SourceService) => A
  ): A

  protected def site(sources: SourceService, budget: Check.Budget): CheckService.Site =
    CheckService.Site(sources = sources, suggestions = Check.Suggestions(3), budget = budget, parser = plain)

  private def plain: Format.Parser = new Format.Parser:
    def nodes(text: Format.Text): Vector[Format.Node] =
      Assertions.assert(Set(Format.Text("On it."), Format.Text("TODO")).contains(text))
      Vector.empty

  private def writer: Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)

  private def plenty: Check.Budget = Check.Budget(2000000L)

  private def titled(citekey: Citekey, title: Source.Title): Item = Item(citekey, Detail.Titled(title))

  private def items(checks: CheckService, rule: Rule): Vector[Item] =
    checks.report(Vector(rule)).fold(problems => fail(problems.toString), _.flatMap(_.items))

  test("each rule lists the sources and findings it is about, in citekey order"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(items(checks, Rule.NoFindings), Vector(titled(nofindings, Source.Title("No findings"))))
      assertEquals(items(checks, Rule.NoPeriod), Vector(titled(noperiod, Source.Title("No period"))))
      assertEquals(items(checks, Rule.NoRegions), Vector(titled(noregions, Source.Title("No regions"))))
      assertEquals(items(checks, Rule.EmptySummary), Vector(titled(nosummary, Source.Title("No summary"))))
      assertEquals(items(checks, Rule.UnassessedStatus), Vector(titled(unassessed, Source.Title("Unassessed"))))
      assertEquals(items(checks, Rule.MissingYear), Vector(titled(noyear, Source.Title("No year"))))
      assertEquals(
        items(checks, Rule.SupersededWithoutEdge),
        Vector(titled(superseded, Source.Title("Superseded")))
      )
      assertEquals(
        items(checks, Rule.UndatedFindings),
        Vector(Item(located, Detail.Claimed(Finding.Id("zqj2010_findings#0"), Finding.Claim("an undated claim"))))
      )
      assertEquals(
        items(checks, Rule.UnlocatedFindings),
        Vector(Item(located, Detail.Claimed(Finding.Id("zqj2010_findings#1"), Finding.Claim("an unlocated claim"))))
      )
    }

  test("the orphans are every source no edge leaves or reaches; a parked edge counts only for its source"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(items(checks, Rule.OrphanSources).map(_.citekey), sources.map(_.citekey).sorted.tail)
    }

  test("an edge to no stored source is dangling, a citekey-shaped one first, with the closest citekeys"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(
        items(checks, Rule.DanglingEdges),
        Vector(
          Item(
            edges,
            Detail.Dangling(Edge.Kind.Cites, Edge.Name("zqb2002"), Check.Form.CitekeyShaped, Vector(nofindings))
          ),
          Item(
            edges,
            Detail.Dangling(
              Edge.Kind.References,
              Edge.Name("zqnobody1900_lost"),
              Check.Form.CitekeyShaped,
              Vector.empty
            )
          )
        )
      )
      assertEquals(
        items(checks, Rule.UnresolvedShortCitekeys),
        Vector(Item(edges, Detail.Resolves(Edge.Kind.Cites, Edge.Name("zqb2002"), nofindings)))
      )
    }

  test("a DOI or file hash shared by two citekeys, compared trimmed and in lower case"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(
        items(checks, Rule.DuplicateDoi),
        Vector(
          Item(doia, Detail.Duplicate(Check.Field.Doi, Check.Text("10.9999/zq.dup"), Vector(doib))),
          Item(doib, Detail.Duplicate(Check.Field.Doi, Check.Text("10.9999/zq.dup"), Vector(doia)))
        )
      )
      assertEquals(
        items(checks, Rule.DuplicateSha256),
        Vector(
          Item(doia, Detail.Duplicate(Check.Field.Sha256, Check.Text("aa00"), Vector(doib))),
          Item(doib, Detail.Duplicate(Check.Field.Sha256, Check.Text("aa00"), Vector(doia)))
        )
      )
    }

  test("a body with no chunks is stale, a figure on a figures/ path is listed with its count"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(items(checks, Rule.StaleChunks), Vector(Item(stale, Detail.Unindexed(Check.Count(95)))))
      assertEquals(items(checks, Rule.LegacyFigureLinks), Vector(Item(figures, Detail.Figures(Check.Count(1)))))
    }

  test("tags not in lowercase_snake_case, years the citekey contradicts, authors with a pipe"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(
        items(checks, Rule.NonCanonicalTag),
        Vector(
          Item(tags, Detail.Tagged(Source.Tag("-zq--x-"), Check.Text("zq_x"))),
          Item(tags, Detail.Tagged(Source.Tag("Zq Oracle"), Check.Text("zq_oracle")))
        )
      )
      assertEquals(
        items(checks, Rule.YearCitekeyMismatch),
        Vector(Item(mismatch, Detail.Mismatch(Check.Text("2014"), Year(2016L))))
      )
      assertEquals(
        items(checks, Rule.AuthorPipe),
        Vector(Item(pipe, Detail.Piped(Source.Author("Zqauthor, Ann | Zqwriter, Bo"))))
      )
    }

  test("every rule is reported, in the order asked"):
    withService(library, plenty) { (checks, _) =>
      assertEquals(checks.report(Rule.all).map(_.map(_.rule)), Right(Rule.all))
    }

  test("the safe fixes resolve the short edge targets and re-cut the stale bodies, by the library's fixer"):
    withService(library, plenty) { (checks, sources) =>
      val fixed = checks.fix(using writer).fold(problems => fail(problems.toString), identity)
      assertEquals(fixed.resolved, Edge.Count(1))
      assertEquals(fixed.reindexed.sources, Check.Count(1))
      assertEquals(fixed.reindexed.remaining, Check.Count(0))
      assertEquals(fixed.reindexed.chunks, Check.Count(3))
      assertEquals(sources.body(stale).map(_.chunks.size), Right(3))
      assertEquals(items(checks, Rule.StaleChunks), Vector.empty)
      assertEquals(items(checks, Rule.UnresolvedShortCitekeys), Vector.empty)
      assertEquals(items(checks, Rule.DanglingEdges).map(_.citekey), Vector(edges))
      assertEquals(
        sources.edges(edges).map(_.resolved.map(edge => (edge.to, edge.kind, edge.creator))),
        Right(Vector((nofindings, Edge.Kind.Cites, Check.fixer)))
      )
      assertEquals(items(checks, Rule.OrphanSources).map(_.citekey).contains(nofindings), false)
    }

  test("the re-cut takes the stale bodies that fit the budget, at least one, and counts the rest"):
    val two = LibraryState(
      sources = library.sources,
      renamed = Map.empty,
      bodies = Map.empty,
      scans = Map(stale -> staleScan, figures -> figureScan),
      edges = Vector.empty,
      unresolved = Vector.empty,
      findings = Vector.empty
    )
    withService(two, Check.Budget(10L)) { (checks, _) =>
      val fixed = checks.fix(using writer).fold(problems => fail(problems.toString), identity)
      assertEquals((fixed.reindexed.sources, fixed.reindexed.remaining), (Check.Count(1), Check.Count(1)))
      assertEquals(items(checks, Rule.StaleChunks).map(_.citekey), Vector(figures))
    }

  test("note-markdown checks each summary before its notes, in citekey order, without the scan"):
    val source = Written(
      citekey = edges,
      title = Source.Title("Formatting"),
      serial = 1L,
      year = Some(Year(2001L)),
      summary = Some(Source.Summary("TODO")),
      notes = Some(Source.Notes("TODO"))
    ).source
    val later = Written(
      citekey = nofindings,
      title = Source.Title("Later formatting"),
      serial = 2L,
      year = Some(Year(2002L)),
      notes = Some(Source.Notes("TODO"))
    ).source
    val seeded = LibraryState(
      sources = Map(later.citekey -> later, source.citekey -> source),
      renamed = Map.empty,
      bodies = Map.empty,
      scans = Map(source.citekey -> Body.Text("TODO")),
      edges = Vector.empty,
      unresolved = Vector.empty,
      findings = Vector.empty
    )
    withService(seeded, plenty) { (checks, _) =>
      val reported = items(checks, Rule.NoteMarkdown)
      assertEquals(reported.map(_.citekey), Vector(edges, edges, nofindings))
      val issues = reported.collect { case Item(_, Detail.Formatted(issue)) => issue }
      assertEquals(issues.map(_.field), Vector(Format.Field.Summary, Format.Field.Notes, Format.Field.Notes))
      assertEquals(issues.map(_.rule), Vector.fill(3)(Format.Rule.Placeholder))
      assert(issues.forall(issue => issue.line == Format.Number(1) && issue.column == Format.Number(1)))
      val _ = checks.fix(using writer).fold(problems => fail(problems.toString), identity)
      assertEquals(items(checks, Rule.NoteMarkdown), reported)
    }
