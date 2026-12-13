package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.rights.Attribution
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, PictureTarget}
import kernel.Newtype

import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite

final class MediaMatchSuite extends FunSuite:
  private type Text = Text.T
  private object Text extends Newtype[String, Pure]:
    def of(text: String): Text = carry(text)

  private def key(text: String): Geocode.Key = Geocode.Key.ofLabel(Place.Label.lift.carried(Text.of(text)))
  private def geography(field: String, place: String): MediaRecord.Geography =
    MediaRecord.Geography(
      MediaRecord.Geography.Field.lift.carried(Text.of(field)),
      MediaRecord.Geography.Value.lift.carried(Text.of(place))
    )
  private def period(start: Long, end: Long): Period =
    Period
      .from(start = Year.fromLong(start).getOrElse(fail("start")), end = Year.fromLong(end).getOrElse(fail("end")))
      .getOrElse(fail("period"))
  private def record(
      fields: Vector[MediaRecord.Geography],
      dates: Option[Period],
      ids: Vector[MediaRecord.ExternalId] = Vector.empty
  ): MediaRecord =
    MediaRecord(
      Asset.Key("object"),
      MediaRecord.Title("Object"),
      Asset.Url("https://zq.example/object"),
      image = None,
      thumbnail = None,
      original = None,
      Left(Attribution.Problem.CreditRequired),
      fields,
      dates,
      ids,
      None
    )
  private def target(dates: Option[Period]): MediaMatch.Place =
    MediaMatch.Place(PictureTarget.Id("site"), Set(key("Athens")), dates)
  private def names: Map[Geocode.Key, Set[PictureTarget.Id]] =
    Map(key("Athens") -> Set(PictureTarget.Id("site")), key("Greece") -> Set(PictureTarget.Id("country")))

  test("the catalogue's whole-name key handles accents, punctuation and the leading article"):
    assertEquals(key("The Áthens (city)"), key("Athens"))
    assertEquals(geography(field = "site", place = "probably Athens").key, None)
    assertEquals(geography(field = "site", place = "Athens?").key, None)
    assertEquals(geography(field = "site", place = "  ").key, None)

  test("museum geography uses the most specific mapped field while maps can use any named location"):
    val rec = record(
      Vector(geography(field = "site", place = "Greece"), geography(field = "country", place = "Athens")),
      Some(period(start = -500L, end = -400L))
    )
    val matching = MediaMatch(rec, target(Some(period(start = -1000L, end = 1L))), names, Map.empty)
    assertEquals(matching.museum(None), Left(MediaMatch.Unmatched.AnotherPlace))
    assert(matching.map(Year(1928L)).isRight)
    val uncertain = MediaMatch(
      record(Vector(geography(field = "site", place = "possibly Athens")), rec.period),
      matching.target,
      names,
      Map.empty
    )
    assertEquals(uncertain.museum(None), Left(MediaMatch.Unmatched.NoPlace))

  test("museum dates are required on both sides, overlap inclusively and respect the maximum year"):
    val fields = Vector(geography(field = "site", place = "Athens"))
    def matching(dates: Option[Period], place: Option[Period]): MediaMatch =
      MediaMatch(record(fields, dates), target(place), names, Map.empty)
    assertEquals(
      matching(dates = None, place = Some(period(start = -1000L, end = 100L))).museum(None),
      Left(MediaMatch.Unmatched.NoDates)
    )
    assertEquals(
      matching(dates = Some(period(start = -500L, end = -400L)), place = None).museum(None),
      Left(MediaMatch.Unmatched.NoPlacePeriod)
    )
    assertEquals(
      matching(dates = Some(period(start = -500L, end = -400L)), place = Some(period(start = -400L, end = 100L)))
        .museum(None)
        .map(MediaMatch.Basis.text),
      Right("site = Athens; 500–400 BCE within 400 BCE–100 CE")
    )
    assertEquals(
      matching(dates = Some(period(start = -500L, end = -401L)), place = Some(period(start = -400L, end = 100L)))
        .museum(None),
      Left(MediaMatch.Unmatched.NoOverlap)
    )
    assertEquals(
      matching(dates = Some(period(start = -500L, end = 2L)), place = Some(period(start = -1000L, end = 100L)))
        .museum(Some(Year(1L))),
      Left(MediaMatch.Unmatched.MadeAfter(Year(1L)))
    )
    assertEquals(
      matching(dates = Some(period(start = -500L, end = -400L)), place = Some(period(start = -1000L, end = 100L)))
        .museum(Some(Year(1L)))
        .map(MediaMatch.Basis.text),
      Right("site = Athens; 500–400 BCE within 1000 BCE–1 CE")
    )

  test("an ambiguous whole name is refused without unique id evidence"):
    val ambiguous = names.updated(key("Athens"), Set(PictureTarget.Id("site"), PictureTarget.Id("other")))
    val rec = record(Vector(geography(field = "site", place = "Athens")), Some(period(start = -500L, end = -400L)))
    val matching = MediaMatch(rec, target(Some(period(start = -1000L, end = 1L))), ambiguous, Map.empty)
    assertEquals(matching.museum(None), Left(MediaMatch.Unmatched.Ambiguous))
    assertEquals(matching.map(Year(1928L)), Left(MediaMatch.Unmatched.Ambiguous))

  test("finer geography takes precedence over broad external ids and unique ids settle ambiguous finer names"):
    val id = MediaRecord.ExternalId(MediaRecord.ExternalId.Scheme("wikidata"), MediaRecord.ExternalId.Id("Q1"))
    val rec =
      record(Vector(geography(field = "site", place = "Athens")), Some(period(start = -500L, end = -400L)), Vector(id))
    val matching = MediaMatch(
      rec,
      target(Some(period(start = -1000L, end = 1L))),
      names,
      Map(id -> Set(PictureTarget.Id("country")))
    )
    val deeper = Set(MediaRecord.Geography.Field("site"))
    assert(matching.withIds(deeper, None).isRight)
    val ambiguous = names.updated(key("Athens"), Set(PictureTarget.Id("site"), PictureTarget.Id("other")))
    val byId = MediaMatch(rec, matching.target, ambiguous, Map(id -> Set(PictureTarget.Id("site"))))
    assertEquals(
      byId.withIds(deeper, None).map(MediaMatch.Basis.text),
      Right("wikidata:Q1 (the record's place id); 500–400 BCE within 1000 BCE–1 CE")
    )
    val another = names.updated(key("Athens"), Set(PictureTarget.Id("other")))
    assertEquals(
      MediaMatch(rec, matching.target, another, Map(id -> Set(PictureTarget.Id("site")))).withIds(deeper, None),
      Left(MediaMatch.Unmatched.FinerAnother(MediaRecord.Geography.Field("site")))
    )
