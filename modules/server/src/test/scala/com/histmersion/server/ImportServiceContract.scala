package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.media.assets.{Asset, PictureTarget}
import domain.media.imports.{ImportCheck, ImportService, ImportTarget, MediaRecord}
import util.database.SharedTransactor
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

abstract class ImportServiceContract extends FunSuite:
  protected def withService[A](use: (ImportService, SharedTransactor) => A): A

  private val provider = Asset.Provider("commons")
  private val creator = Creator.unrecorded

  private def admitted[A](use: ImportService => Granted.MediaWrite ?=> A): A =
    withService { (service, _) =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      use(service)
    }

  private def loaded[A](result: Either[Problems, A]): A = result.fold(problems => fail(problems.toString), identity)

  test("checkpoints join an ambient write and roll back with its other operations"):
    withService { (service, transactions) =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val target = PictureTarget.Event(PictureTarget.Id("atomic"))
      val refusal = NonEmptyVector.one(ImportTarget.Problem.Missing(target))
      val refused = transactions.atomically {
        service.checked(provider, target, ImportCheck.Count.of(Vector.empty), None, creator).flatMap { _ =>
          assertEquals(loaded(service.checks(provider)).map(_.target), Vector(target))
          Left(refusal)
        }
      }
      assertEquals(refused, Left(refusal))
      assertEquals(service.checks(provider), Right(Vector.empty))
      loaded(transactions.atomically {
        service.checked(provider, target, ImportCheck.Count.of(Vector.empty), None, creator)
      })
      assertEquals(loaded(service.checks(provider)).map(_.target), Vector(target))
    }

  test("the checked providers count every stored checkpoint, a provider no collection serves among them"):
    admitted { service =>
      val gone = Asset.Provider("zq-gone")
      Vector(PictureTarget.Id("a"), PictureTarget.Id("b")).foreach { key =>
        loaded(service.checked(gone, PictureTarget.Event(key), ImportCheck.Count.of(Vector.empty), None, creator))
      }
      loaded(
        service.checked(
          provider,
          PictureTarget.Event(PictureTarget.Id("c")),
          ImportCheck.Count.of(Vector.empty),
          None,
          creator
        )
      )
      assertEquals(
        service.checkedProviders,
        Right(Vector(provider -> ImportCheck.Targets(1L), gone -> ImportCheck.Targets(2L)))
      )
    }

  test("a shared read-only scope refuses checkpoint writes without publishing them"):
    withService { (service, transactions) =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      val target = PictureTarget.Event(PictureTarget.Id("read-only"))
      val _ = intercept[IllegalStateException] {
        transactions.readOnly(service.checked(provider, target, ImportCheck.Count.of(Vector.empty), None, creator))
      }
      assertEquals(service.checks(provider), Right(Vector.empty))
    }

  private def candidate(target: PictureTarget, qid: Option[ImportCheck.Qid]): ImportTarget = ImportTarget(
    target,
    qid,
    ImportTarget.Count(1),
    ImportTarget.Count(1),
    ImportTarget.Preference.Other,
    ImportTarget.Mapped.Yes,
    Set.empty
  )

  private def query(selection: ImportTarget.Selection): ImportTarget.Query = ImportTarget.Query(
    provider,
    selection,
    None,
    ImportTarget.Limit(20),
    ImportTarget.Refresh.Reuse,
    None
  )

  test("Wikidata deduplicates places by source support before preferring sites and keeps events first"):
    admitted { service =>
      val shared = Some(ImportCheck.Qid("Q1"))
      val site = candidate(PictureTarget.Place(PictureTarget.Id("site")), shared)
        .modify(_.preference)
        .setTo(ImportTarget.Preference.Site)
      val other = candidate(PictureTarget.Place(PictureTarget.Id("other")), shared)
        .modify(_.sources)
        .setTo(ImportTarget.Count(2))
      val first = candidate(PictureTarget.Place(PictureTarget.Id("first")), Some(ImportCheck.Qid("Q2")))
        .modify(_.preference)
        .setTo(ImportTarget.Preference.Site)
      val event = candidate(PictureTarget.Event(PictureTarget.Id("event")), shared)
      val unmapped = candidate(PictureTarget.Place(PictureTarget.Id("unmapped")), Some(ImportCheck.Qid("Q3")))
        .modify(_.mapped)
        .setTo(ImportTarget.Mapped.No)
      val candidates = Vector(other, unmapped, site, first, event)
      assertEquals(
        loaded(service.targets(candidates, query(ImportTarget.Selection.Wikidata))),
        Vector(event, first, other)
      )
      val limited = query(ImportTarget.Selection.Wikidata).modify(_.limit).setTo(ImportTarget.Limit(1))
      assertEquals(loaded(service.targets(candidates, limited)), Vector(event))
    }

  test("QID checkpoints cover equivalent places but event checks do not consume place candidates in reverse"):
    admitted { service =>
      val shared = Some(ImportCheck.Qid("Q1"))
      val place = candidate(PictureTarget.Place(PictureTarget.Id("place")), shared)
      val event = candidate(PictureTarget.Event(PictureTarget.Id("event")), shared)
      loaded(service.checked(provider, place.target, ImportCheck.Count.of(Vector.empty), shared, creator))
      assertEquals(loaded(service.targets(Vector(place, event), query(ImportTarget.Selection.Wikidata))), Vector(event))
      assertEquals(loaded(service.targets(Vector(place), query(ImportTarget.Selection.Places))), Vector.empty)
      val external = place.modify(_.target).setTo(PictureTarget.Place(PictureTarget.Id("equivalent")))
      assertEquals(loaded(service.targets(Vector(external), query(ImportTarget.Selection.Wikidata))), Vector.empty)
      assertEquals(loaded(service.targets(Vector(external), query(ImportTarget.Selection.Places))), Vector(external))
    }

  test("refresh excludes checks at the cutoff and explicit targets bypass their checks"):
    admitted { service =>
      val target = candidate(PictureTarget.Event(PictureTarget.Id("event")), Some(ImportCheck.Qid("Q1")))
      loaded(service.checked(provider, target.target, ImportCheck.Count.of(Vector.empty), target.qid, creator))
      val refresh = query(ImportTarget.Selection.Events).modify(_.refresh).setTo(ImportTarget.Refresh.Refresh)
      assertEquals(loaded(service.targets(Vector(target), refresh)), Vector(target))
      val cutoff = refresh.modify(_.since).setTo(Some(Asset.Time.of(TestComposition.clock)))
      assertEquals(loaded(service.targets(Vector(target), cutoff)), Vector.empty)
      assertEquals(
        loaded(service.targets(Vector(target), cutoff.modify(_.target).setTo(Some(target.target)))),
        Vector(target)
      )
    }

  test("explicit selection refuses incompatible kinds, absent targets and missing required identifiers"):
    admitted { service =>
      val place = candidate(PictureTarget.Place(PictureTarget.Id("place")), None)
        .modify(_.mapped)
        .setTo(ImportTarget.Mapped.No)
      val event = candidate(PictureTarget.Event(PictureTarget.Id("event")), None)
      val places = query(ImportTarget.Selection.Places).modify(_.target).setTo(Some(place.target))
      assertEquals(loaded(service.targets(Vector(place), places)), Vector(place))
      val wikidata = places.modify(_.selection).setTo(ImportTarget.Selection.Wikidata)
      assertEquals(
        service.targets(Vector(place), wikidata).left.map(_.toVector),
        Left(Vector(ImportTarget.Problem.NoWikidata(place.target)))
      )
      assertEquals(
        service.targets(Vector.empty, places).left.map(_.toVector),
        Left(Vector(ImportTarget.Problem.Missing(place.target)))
      )
      val wrong = places.modify(_.target).setTo(Some(event.target))
      assertEquals(
        service.targets(Vector(event), wrong).left.map(_.toVector),
        Left(Vector(ImportTarget.Problem.Incompatible(event.target, ImportTarget.Selection.Places)))
      )
      assertEquals(
        service.targets(Vector.empty, wrong).left.map(_.toVector),
        Left(Vector(ImportTarget.Problem.Incompatible(event.target, ImportTarget.Selection.Places)))
      )
      val scheme = MediaRecord.ExternalId.Scheme("pleiades")
      val carrying = places.modify(_.selection).setTo(ImportTarget.Selection.Carrying(scheme))
      assertEquals(
        service.targets(Vector(place), carrying).left.map(_.toVector),
        Left(Vector(ImportTarget.Problem.MissingCarried(place.target, scheme)))
      )
      val linked = place.modify(_.carried).setTo(Set(MediaRecord.ExternalId(scheme, MediaRecord.ExternalId.Id("1"))))
      assertEquals(loaded(service.targets(Vector(linked), carrying)), Vector(linked))
    }

  test("checks retain the last QID, replace the count and isolate collection checkpoints"):
    admitted { service =>
      val target = PictureTarget.Event(PictureTarget.Id("event"))
      val qid = ImportCheck.Qid("Q42")
      val first = ImportCheck.Count.of(Vector(Asset.Key("a"), Asset.Key("a"), Asset.Key("b")))
      val second = ImportCheck.Count.of(Vector.empty)
      loaded(service.checked(provider, target, first, Some(qid), creator))
      loaded(service.checked(Asset.Provider("commons-depicts"), target, first, None, creator))
      loaded(service.checked(provider, target, second, None, creator))
      val found = loaded(service.checks(provider))
      assertEquals(found.size, 1)
      assertEquals(found.map(_.found), Vector(second))
      assertEquals(found.map(_.qid), Vector(Some(qid)))
      assertEquals(found.map(_.checked), Vector(Asset.Time.of(TestComposition.clock)))
      assertEquals(loaded(service.checks(Asset.Provider("commons-depicts"))).map(_.found), Vector(first))
      assertEquals(service.checks(Asset.Provider("not-checked")), Right(Vector.empty))
    }

  test("checkpoint order follows target kind then code points under a linguistic database collation"):
    admitted { service =>
      val keys = Vector(
        PictureTarget.Id("😀"),
        PictureTarget.Id("\uE000"),
        PictureTarget.Id("é"),
        PictureTarget.Id("a"),
        PictureTarget.Id("A"),
        PictureTarget.Id("!"),
        PictureTarget.Id("Z")
      )
      val targets = keys.map(PictureTarget.Place(_)) ++ keys.map(PictureTarget.Event(_))
      targets.foreach(target =>
        loaded(service.checked(provider, target, ImportCheck.Count.of(Vector.empty), None, creator))
      )
      val ordered = Vector(
        PictureTarget.Id("!"),
        PictureTarget.Id("A"),
        PictureTarget.Id("Z"),
        PictureTarget.Id("a"),
        PictureTarget.Id("é"),
        PictureTarget.Id("\uE000"),
        PictureTarget.Id("😀")
      )
      val expected = ordered.map(PictureTarget.Event(_)) ++ ordered.map(PictureTarget.Place(_))
      assertEquals(loaded(service.checks(provider)).map(_.target), expected)
    }
