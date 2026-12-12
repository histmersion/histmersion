package com.histmersion
package domain.catalogue.places.refinement

import domain.catalogue.places.{Place, PlaceService}
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal

import munit.FunSuite

abstract class ServiceContract extends FunSuite:
  protected def withService[A](use: (Service, PlaceService) => A): A

  test("only never-asked mapped Wikidata sites qualify, in id order with their import class"):
    withService { (service, _) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      val pending = service.pending().toOption.get
      assertEquals(pending.map(_.id), Vector(Place.Id("wikidata_q1"), Place.Id("wikidata_q5")))
      assertEquals(pending.map(_.item), Vector(SiteType.Item("Q1"), SiteType.Item("Q5")))
      assertEquals(pending.headOption.flatMap(_.imported), Some(SiteType.Item("Q515")))
    }

  test("typed and answered untyped sites are marked asked and visible through place reads"):
    withService { (service, places) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      val typed = SiteType.Result(Place.Id("wikidata_q1"), Some(SiteType.Kind.Sanctuary))
      val untyped = SiteType.Result(Place.Id("wikidata_q5"), None)
      assertEquals(service.setTypes(Vector(typed, untyped)), Right(()))
      assertEquals(service.pending(), Right(Vector.empty))
      assertEquals(service.pending(SiteType.Refresh.Refresh).toOption.get.map(_.id), Vector(typed.id, untyped.id))
      assertEquals(places.get(typed.id, None).toOption.get.siteType, Some(Place.Entry.SiteType("sanctuary")))
      assertEquals(places.get(untyped.id, None).toOption.get.siteType, None)
      assertEquals(service.setTypes(Vector(typed, untyped)), Right(()))
      assertEquals(service.pending(), Right(Vector.empty))
    }

  test("a missing or foreign-source id is not written"):
    withService { (service, places) =>
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      assertEquals(
        service.setTypes(
          Vector(
            SiteType.Result(Place.Id("missing"), Some(SiteType.Kind.Settlement)),
            SiteType.Result(Place.Id("wikidata_q3"), Some(SiteType.Kind.Settlement))
          )
        ),
        Right(())
      )
      assertEquals(places.get(Place.Id("wikidata_q3"), None).toOption.get.siteType, None)
      assertEquals(service.pending().toOption.get.size, 2)
    }
