package com.histmersion
package domain.media.imports

import domain.catalogue.events.Event
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.{FindingPlaces, PictureCatalogue, Place}
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, PictureTarget}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class ImportSnapshotSuite extends FunSuite:
  private def site = PictureCatalogue.Site(
    Place.Id("pleiades_123"),
    Place.Label("The Tell (ancient)"),
    Place.Kind("site"),
    Place.Period(start = None, end = None),
    None
  )
  private def target = PictureTarget.Place(PictureTarget.Id("pleiades_123"))
  private def period = Period.from(start = Year(-200L), end = Year(-100L)).toOption.get
  private def evidence = Vector(
    ImportSnapshot.Evidence(FindingPlaces.Finding.Id("source#1"), Asset.Source("source"), Some(period)),
    ImportSnapshot.Evidence(FindingPlaces.Finding.Id("source#2"), Asset.Source("source"), None)
  )
  private def catalogue = PictureCatalogue(
    Vector(site),
    Vector.empty,
    Vector(PictureCatalogue.Name(site.id, Place.Name.Value("Mound"))),
    Vector(
      PictureCatalogue
        .Link(site.id, Place.Link.Scheme("wikidata"), Place.Link.ExternalId("Q2"), Place.Link.Relation("see_also")),
      PictureCatalogue
        .Link(site.id, Place.Link.Scheme("wikidata"), Place.Link.ExternalId("Q3"), Place.Link.Relation("exact_match"))
    ),
    evidence.map(finding => PictureCatalogue.Placement(site.id, finding.finding))
  )

  test("mapped targets count distinct sources and inherit a bounded finding span"):
    val snapshot = ImportSnapshot.from(catalogue, evidence).toOption.get
    val candidate = snapshot.candidates.headOption.get
    assertEquals(candidate.target, target)
    assertEquals(candidate.sources, ImportTarget.Count(1))
    assertEquals(candidate.findings, ImportTarget.Count(2))
    assertEquals(candidate.mapped, ImportTarget.Mapped.Yes)
    assertEquals(candidate.preference, ImportTarget.Preference.Site)
    assertEquals(candidate.qid, Some(ImportCheck.Qid("Q3")))
    assertEquals(snapshot.context.places(target).period, Some(period))
    assertEquals(snapshot.context.names(Geocode.Key.ofLabel(Place.Label("Mound"))), Set(target.key))
    assertEquals(snapshot.context.names(Geocode.Key.ofLabel(Place.Label("Tell"))), Set(target.key))
    assertEquals(snapshot.jobs, MediaJobs.Snapshot(snapshot.candidates, snapshot.context))

  test("only exact links and the target's own gazetteer id enter identifier matching"):
    val snapshot = ImportSnapshot.from(catalogue, evidence).toOption.get
    assertEquals(
      snapshot.context.facts(target).ids,
      Vector(
        MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("pleiades"), MediaRecord.ExternalId.Id("123")),
        MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("wikidata"), MediaRecord.ExternalId.Id("Q3"))
      )
    )
    assertEquals(snapshot.context.ids.keySet, snapshot.context.facts(target).ids.toSet)

  test("punctuation-only names never enter geographical matching"):
    val blank = catalogue.modify(_.names).using(_ :+ PictureCatalogue.Name(site.id, Place.Name.Value("...")))
    val snapshot = ImportSnapshot.from(blank, evidence).toOption.get
    val empty = Geocode.Key.ofLabel(Place.Label("..."))
    assertEquals(Geocode.Key.present(empty), None)
    assert(!snapshot.context.names.contains(empty))
    assert(!snapshot.context.places(target).keys.contains(empty))

  test("unmapped names cannot create false ambiguity and open periods stay undated"):
    val unmapped = site.modify(_.id).setTo(Place.Id("elsewhere"))
    val withUnmapped = catalogue.modify(_.places).using(_ :+ unmapped)
    val snapshot = ImportSnapshot.from(withUnmapped, evidence).toOption.get
    val elsewhere = PictureTarget.Place(PictureTarget.Id("elsewhere"))
    assertEquals(snapshot.context.places(elsewhere).period, None)
    assertEquals(snapshot.context.names(Geocode.Key.ofLabel(Place.Label("Tell"))), Set(target.key))
    assertEquals(snapshot.candidates.find(_.target == elsewhere).map(_.mapped), Some(ImportTarget.Mapped.No))

  test("a bounded place span takes precedence over findings and partial spans use finding dates"):
    val bounded = site.modify(_.period).setTo(Place.Period(start = Some(Year(-300L)), end = Some(Year(-250L))))
    val snapshot = ImportSnapshot.from(catalogue.modify(_.places).setTo(Vector(bounded)), evidence).toOption.get
    assertEquals(snapshot.context.places(target).period, Period.from(start = Year(-300L), end = Year(-250L)).toOption)
    val partial = site.modify(_.period).setTo(Place.Period(start = Some(Year(-300L)), end = None))
    val fallback = ImportSnapshot.from(catalogue.modify(_.places).setTo(Vector(partial)), evidence).toOption.get
    assertEquals(fallback.context.places(target).period, Some(period))

  test("own ids follow master's accepted numeric schemes and Wikidata spelling"):
    assertEquals(
      MediaRecord.ExternalId.ofPlace(PictureTarget.Id("wikidata_q42")),
      Some(MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("wikidata"), MediaRecord.ExternalId.Id("Q42")))
    )
    assertEquals(
      MediaRecord.ExternalId.ofPlace(PictureTarget.Id("geonames_123")),
      Some(MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("geonames"), MediaRecord.ExternalId.Id("123")))
    )
    assertEquals(MediaRecord.ExternalId.ofPlace(PictureTarget.Id("pleiades_bad")), None)
    assertEquals(MediaRecord.ExternalId.ofPlace(PictureTarget.Id("wikidata_q0")), None)
    assertEquals(MediaRecord.ExternalId.ofPlace(PictureTarget.Id("local_123")), None)

  test("event snapshots retain Wikidata and bounded dates without entering place matching"):
    val event = PictureCatalogue.Occurrence(
      Event.Id("event"),
      Event.Label("Event"),
      Some(Event.Wikidata("Q123")),
      Place.Period(start = Some(Year(-200L)), end = Some(Year(-100L)))
    )
    val snapshot = ImportSnapshot.from(catalogue.modify(_.events).setTo(Vector(event)), evidence).toOption.get
    val eventTarget = PictureTarget.Event(PictureTarget.Id("event"))
    assertEquals(snapshot.candidates.find(_.target == eventTarget).flatMap(_.qid), Some(ImportCheck.Qid("Q123")))
    assertEquals(snapshot.context.facts(eventTarget).period, Some(period))
    assert(!snapshot.context.places.contains(eventTarget))
