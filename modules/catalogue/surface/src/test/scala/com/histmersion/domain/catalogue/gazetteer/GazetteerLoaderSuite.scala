package com.histmersion.domain.catalogue.gazetteer

import com.histmersion.domain.catalogue.places.Place
import munit.FunSuite

final class GazetteerLoaderSuite extends FunSuite:
  private def records(text: String): Vector[Gazetteer.GazRecord] =
    GazetteerLoader
      .ndjson(
        text,
        dataset = Gazetteer.DatasetName.lifted("zq"),
        defaultKind = Place.Kind.lifted("site"),
        defaultSource = None,
        bareIds = true
      )
      .fold(problems => fail(problems.toString), identity)

  private def names(record: Gazetteer.GazRecord): Vector[(String, Option[String])] =
    record.names.map(name =>
      (Gazetteer.GazName.Name.rawOf(name.name), name.lang.map(lang => Gazetteer.GazName.Lang.rawOf(lang)))
    )

  test("a name with a language keeps it, a name without one or with a blank one has none"):
    val feature =
      """{"@id":"zq1","type":"Feature","properties":{"title":"Zqalpha"},"names":[{"toponym":"Zqalpha","lang":" EN "},""" +
        """{"toponym":"Zqalpha"},{"toponym":"Zqalphaville","lang":"  "}],""" +
        """"descriptions":[{"value":"a hill","lang":"en"},{"value":"a mound"}]}"""
    val record = records(feature).headOption.getOrElse(fail("no record"))
    assertEquals(names(record), Vector(("Zqalpha", None), ("Zqalpha", Some("en")), ("Zqalphaville", None)))
    assertEquals(
      record.descriptions.map(description =>
        (
          Gazetteer.GazDescription.Text.rawOf(description.text),
          description.lang.map(lang => Gazetteer.GazDescription.Lang.rawOf(lang))
        )
      ),
      Vector(("a hill", Some("en")), ("a mound", None))
    )

  test("a feature without a label gains no empty name and is labelled by its id"):
    val record = records("""{"@id":"zq2","type":"Feature","properties":{}}""").headOption.getOrElse(fail("no record"))
    assertEquals(names(record), Vector.empty)
    assertEquals(Gazetteer.GazRecord.Label.rawOf(record.label), "zq2")
