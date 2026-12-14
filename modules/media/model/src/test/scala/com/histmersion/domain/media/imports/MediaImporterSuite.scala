package com.histmersion
package domain.media.imports

import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.rights.{Attribution, Licence}
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, MediaRole, PictureTarget}

import hearth.kindlings.optics.syntax.*
import munit.FunSuite

final class MediaImporterSuite extends FunSuite:
  private val target = PictureTarget.Place(PictureTarget.Id("site"))
  private val key = Geocode.Key.ofLabel(Place.Label("Athens"))
  private val period = Period.from(start = Year(-500L), end = Year(-400L)).getOrElse(fail("period"))
  private val place = MediaMatch.Place(target.key, Set(key), Some(period))
  private val names = Map(key -> Set(target.key))
  private val policy = LicencePolicy.of(Licence.AllowList("cc0,public-domain,cc-by,cc-by-sa"))
  private val credit = Attribution.Credit.from("  Museum  ").getOrElse(fail("credit"))
  private val rights = Attribution.cc0(None, credit, Licence.Url("https://creativecommons.org/publicdomain/zero/1.0/"))

  private def record(key: Asset.Key): MediaRecord = MediaRecord(
    key,
    MediaRecord.Title("Object"),
    Asset.Url("https://museum.example/object"),
    image = Some(Asset.Url("https://museum.example/image.jpg")),
    thumbnail = None,
    original = None,
    Right(rights),
    Vector(MediaRecord.Geography(MediaRecord.Geography.Field("site"), MediaRecord.Geography.Value("Athens"))),
    Some(period),
    Vector.empty,
    None
  )

  private def use(key: Asset.Key): MediaImporter.Use =
    MediaImporter.Use(target, record(key), MediaRole.Object, None)

  private def importer(rule: MediaImporter.Rule, limit: MediaImporter.Limit): MediaImporter =
    MediaImporter(rule, policy, limit, None)

  test("searched collections preserve relevance before the cap and deduplicate only within each target"):
    val importing = importer(MediaImporter.Rule.Museum, MediaImporter.Limit(1))
    val first = use(Asset.Key("z"))
    val next = use(Asset.Key("a"))
    val otherTarget = PictureTarget.Place(PictureTarget.Id("other"))
    val other = next.modify(_.target).setTo(otherTarget)
    val places = Map(target -> place, otherTarget -> place)
    val planned = importing.plan(Vector(first, first, next, other), places, names, Map.empty)
    assertEquals(planned.decisions.size, 3)
    assertEquals(planned.kept.map(_.use), Vector(first, other))
    assertEquals(planned.files, Vector(Asset.Key("z"), Asset.Key("a")))
    assertEquals(importing.plan(Vector(first), places, names, Map.empty).kept.map(_.rights), Vector(rights))

  test("own batches retain each statement, its role and order without requiring place facts"):
    val importing = importer(MediaImporter.Rule.Own, MediaImporter.Limit(1))
    val image = use(Asset.Key("image"))
    val map = image.modify(_.role).setTo(MediaRole.Map)
    val event = image.modify(_.target).setTo(PictureTarget.Event(PictureTarget.Id("event")))
    val planned = importing.plan(Vector(image, map, event), Map.empty, Map.empty, Map.empty)
    assertEquals(planned.kept.map(_.use), Vector(image, map, event))
    assertEquals(planned.files, Vector(Asset.Key("image")))

  test("withholding, missing credits and disallowed licences are rejected before geographical matching"):
    val importing = importer(MediaImporter.Rule.Museum, MediaImporter.Limit(3))
    val withheld =
      use(Asset.Key("withheld")).modify(_.record.withheld).setTo(Some(MediaRecord.Withheld("human remains")))
    val uncredited =
      use(Asset.Key("uncredited")).modify(_.record.rights).setTo(Left(Attribution.Problem.CreditRequired))
    val unknown = Attribution.stated(Licence.Statement("unrecognized"), None, None, credit)
    val refused = use(Asset.Key("unknown")).modify(_.record.rights).setTo(Right(unknown))
    val planned = importing.plan(Vector(withheld, uncredited, refused), Map(target -> place), names, Map.empty)
    assertEquals(planned.kept, Vector.empty)
    assertEquals(
      planned.decisions.map(_.result.left.toOption),
      Vector(
        Some(MediaImporter.Rejection.Withheld(MediaRecord.Withheld("human remains"))),
        Some(MediaImporter.Rejection.Attribution(Attribution.Problem.CreditRequired)),
        Some(MediaImporter.Rejection.Licence(Asset.Key("unknown")))
      )
    )
    assertEquals(
      planned.revoked(Set(Asset.Key("withheld"), Asset.Key("unknown"))).map(_.use),
      Vector(withheld, refused)
    )

  test("completion rejudges the final rights and rejects a provider changing the key"):
    val importing = importer(MediaImporter.Rule.Museum, MediaImporter.Limit(1))
    val item = use(Asset.Key("object"))
    val accepted = importing.judge(item, place, names, Map.empty).getOrElse(fail("admitted item"))
    val finalRights = Attribution.stated(Licence.Statement("all-rights-reserved"), None, None, credit)
    val completed = item.record.modify(_.rights).setTo(Right(finalRights))
    assertEquals(
      importing.completed(accepted, completed, place, names, Map.empty),
      Left(MediaImporter.Rejection.Licence(item.record.key))
    )
    val changed = item.record.modify(_.key).setTo(Asset.Key("different"))
    assertEquals(
      importing.completed(accepted, changed, place, names, Map.empty),
      Left(MediaImporter.Rejection.ChangedKey(item.record.key))
    )

  test("a geography rejection does not revoke a stored picture with reusable rights"):
    val importing = importer(MediaImporter.Rule.Museum, MediaImporter.Limit(1))
    val item = use(Asset.Key("object"))
    val planned = importing.plan(Vector(item), Map(target -> place), Map.empty, Map.empty)
    assertEquals(planned.kept, Vector.empty)
    assertEquals(planned.revoked(Set(item.record.key)), Vector.empty)
