package com.histmersion
package domain.library.sources

import domain.kernel.time.{Period, Year}
import domain.library.Citekey

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class SourceFoldSuite extends FunSuite:
  test("rename suggestions reserve current labels and aliases before suggesting a free typed citekey"):
    val key = Citekey("same2000_work")
    val title = Source.Title("The work of Hittite Kings")
    assertEquals(Source.Title.renameSuggestion(title, key, Set.empty), Some(Citekey("same2000_workhittite")))
    assertEquals(
      Source.Title.renameSuggestion(title, key, Set(Citekey("same2000_workhittite"), Citekey("same2000_workb"))),
      Some(Citekey("same2000_workc"))
    )
    assertEquals(
      Source.Title.renameSuggestion(Source.Title("the of and"), key, Set.empty),
      Some(Citekey("same2000_workb"))
    )

  test("fold canonical sources with field decisions while preserving local identity and provenance"):
    val left = Samples.tell
      .modify(_.title)
      .setTo(Source.Title("Perspectives on Hittite civilization"))
      .modify(_.authors)
      .setTo(Vector(Source.Author("Güterbock, H. G.")))
      .modify(_.tags)
      .setTo(Vector(Source.Tag("hittites"), Source.Tag("Storm-God")))
      .modify(_.topics)
      .setTo(Vector(Source.Topic("Anatolia")))
      .modify(_.notes)
      .setTo(Some(Source.Notes("home's")))
      .modify(_.doi)
      .setTo(None)
    val right = Samples.bare
      .modify(_.title)
      .setTo(Source.Title("Perspectives on Hittite Civilization: Selected Writings"))
      .modify(_.authors)
      .setTo(Vector(Source.Author("Güterbock, Hans Gustav")))
      .modify(_.tags)
      .setTo(Vector(Source.Tag("storm_god"), Source.Tag("religion")))
      .modify(_.topics)
      .setTo(Vector(Source.Topic("anatolia"), Source.Topic("Religion")))
      .modify(_.notes)
      .setTo(Some(Source.Notes("work's")))
      .modify(_.doi)
      .setTo(Some(Source.Doi("10.5555/oip26")))
      .modify(_.status)
      .setTo(Source.Status.Retracted)
      .modify(_.citedBy)
      .setTo(Some(Source.Count(30)))
    val result = left.folded(right, left.citekey, Map(Source.Field.Notes -> Source.Choice.Concat))
    assertEquals(result.uid, left.uid)
    assertEquals(result.origin, left.origin)
    assertEquals(result.creator, left.creator)
    assertEquals(result.updated, left.updated)
    assertEquals(result.provenance, left.provenance)
    assertEquals(result.title, right.title)
    assertEquals(result.authors, right.authors)
    assertEquals(result.doi, right.doi)
    assertEquals(result.tags, Vector(Source.Tag("hittites"), Source.Tag("Storm-God"), Source.Tag("religion")))
    assertEquals(result.topics, Vector(Source.Topic("Anatolia"), Source.Topic("Religion")))
    assertEquals(result.notes, Some(Source.Notes("home's\n\nwork's")))
    assertEquals(result.status, left.status)
    assertEquals(result.citedBy, Some(Source.Count(30)))
    val original = right.modify(_.sha256).setTo(Some(Source.Sha256("offered-original")))
    assertEquals(left.folded(original, left.citekey, Map.empty).sha256, left.sha256)
    assertEquals(
      left.folded(original, left.citekey, Map(Source.Field.Body -> Source.Choice.Right)).sha256,
      original.sha256
    )
    assertEquals(left.folded(right, left.citekey, Map(Source.Field.Status -> Source.Choice.Right)).status, right.status)
    assertEquals(
      left.modify(_.status).setTo(Source.Status.Unassessed).folded(right, left.citekey, Map.empty).status,
      right.status
    )

  test("period decisions, DOI resolver normalization and same-work evidence use canonical fields"):
    val left = Samples.tell
      .modify(_.period)
      .setTo(Some(Period.from(Year(-1500L), Year(-1300L)).toOption.get))
      .modify(_.doi)
      .setTo(Some(Source.Doi(" HTTPS://DX.DOI.ORG/10.5555/WORK ")))
      .modify(_.year)
      .setTo(Some(Year(2000L)))
      .modify(_.title)
      .setTo(Source.Title("Ḫattuša: walls"))
    val right = Samples.bare
      .modify(_.period)
      .setTo(Some(Period.from(Year(-1400L), Year(-1100L)).toOption.get))
      .modify(_.doi)
      .setTo(Some(Source.Doi("doi:10.5555/work")))
      .modify(_.year)
      .setTo(Some(Year(2001L)))
      .modify(_.title)
      .setTo(Source.Title("WALLS Hattusa"))
    val fields = left.differing(right)
    assert(!fields(Source.Field.Doi))
    assert(!fields(Source.Field.Year))
    assert(fields(Source.Field.Period))
    assertEquals(
      left.folded(right, left.citekey, Map(Source.Field.Period -> Source.Choice.Hull)).period,
      Period.from(Year(-1500L), Year(-1100L)).toOption
    )
    val evidence = left.evidence(
      right,
      isbns = Vector(Source.Isbn("0-306-40615-2")),
      offeredIsbns = Vector(Source.Isbn("9780306406157")),
      aliases = Set(right.citekey),
      offeredAliases = Set.empty
    )
    assertEquals(evidence.strong, Set(Source.Key.Doi, Source.Key.Isbn))
    assert(evidence.clues(Source.Clue.TitleFingerprint))
    assert(evidence.clues(Source.Clue.Alias))
    assert(
      !Samples.bare
        .evidence(Samples.bare, Vector.empty, Vector.empty, Set.empty, Set.empty)
        .strong
        .contains(Source.Key.Original)
    )
    assertEquals(left.folded(right, Citekey("folded2000_work"), Map.empty).citekey, Citekey("folded2000_work"))
