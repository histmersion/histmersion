package com.histmersion
package domain.library.search

import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.library.Citekey
import domain.library.findings.Finding
import domain.library.sources.Samples
import util.identity.Record

import munit.FunSuite

import java.time.Instant

abstract class SourcePlacesServiceContract extends FunSuite:
  protected def withService[A](placed: Vector[Search.Placed])(use: SourcePlacesService => A): A

  protected def rebuilt(places: SourcePlacesService): Either[?, SourcePlaces.Rebuilt] =
    places.rebuild(using Granted.LibraryWrite(Principal.Local))

  protected def tell: Citekey = Citekey("zqalpha1990_tell")
  protected def cove: Citekey = Citekey("zqbeta2001_cove")
  protected def land: Place.Id = Place.Id("zq_land")
  protected def port: Place.Id = Place.Id("zq_port")

  protected def finding(id: Finding.Id, citekey: Citekey): Finding = Finding(
    id = id,
    uid = Id.v7[Record](Instant.parse("2026-12-05T09:10:00Z"), Id.Random(high = 5L, low = 6L)),
    citekey = citekey,
    claim = Finding.Claim("A claim."),
    region = None,
    point = None,
    period = None,
    periodName = None,
    tags = Vector.empty,
    confidence = None,
    significance = None,
    creator = Creator.Unknown(job = None),
    created = None,
    updated = Finding.Time.lift.carried(Samples.Moment.at("2026-12-03T10:00:00Z")),
    origin = Samples.origin
  )

  protected def placed: Vector[Search.Placed] = Vector(
    Search.Placed(finding(Finding.Id("zqalpha1990_tell#0"), tell), Vector(land, port)),
    Search.Placed(finding(Finding.Id("zqalpha1990_tell#1"), tell), Vector(land)),
    Search.Placed(finding(Finding.Id("zqbeta2001_cove#0"), cove), Vector(port)),
    Search.Placed(finding(Finding.Id("zqbeta2001_cove#1"), cove), Vector.empty)
  )

  test("nothing has drifted when the findings' places were written by the ordinary writes"):
    withService(placed) { places =>
      assertEquals(places.drift, Right(Vector.empty))
    }

  test("a rebuild writes one link per source and place its findings hold, and leaves nothing drifted"):
    withService(placed) { places =>
      assertEquals(rebuilt(places), Right(SourcePlaces.Rebuilt(SourcePlaces.Count.of(SourcePlaces.of(placed)))))
      assertEquals(SourcePlaces.of(placed).size, 3)
      assertEquals(places.drift, Right(Vector.empty))
    }
