package com.histmersion
package server

import api.catalogue.pictures.CardPicture.Role
import api.media.imports.MediaImport
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, Bytes, PictureTarget, TargetFacts}
import domain.media.imports.{
  CollectionImport,
  ImportCheck,
  ImportProvider,
  ImportReports,
  ImportSnapshot,
  ImportTarget,
  LicencePolicy,
  MediaJobs,
  MediaMatch,
  MediaRecord
}
import kernel.boundary.text.Show.shown
import plugin.api.Settings

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString}
import hearth.kindlings.jsoniterjson.{Json, JsonObject}
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import io.scalaland.chimney.dsl.*
import munit.FunSuite

abstract class BuiltinImportOracleContract extends FunSuite:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  test("builtin previews and imports retain original reports, traffic and stored renditions on one state"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.unrecorded
      val snapshot = BuiltinImportOracleContract.snapshot
      snapshot.context.facts.foreach { (target, facts) =>
        target match
          case PictureTarget.Place(id) =>
            val _ = loaded(
              world.places.add(
                Place.Add(
                  Place.Id.lift.carried(id),
                  Place.Label.lift.carried(facts.label),
                  Place.Kind("site"),
                  facts.point.get,
                  Place.Source("local"),
                  Vector.empty,
                  None,
                  None
                )
              )
            )
          case PictureTarget.Event(_) | PictureTarget.Source(_) => ()
      }
      val trace = BuiltinMediaFixture(world)
      val sections = BuiltinMediaFixture.sections.take(22)
      val cases = sections.zipWithIndex
      assertEquals(cases.size, 22)
      cases.foreach { (section, index) =>
        val name = section.takeWhile(_ != ' ')
        val described = loaded(trace.providers.resolve(ImportProvider.Name.lift.carried(Settings.Text.of(name))))
        val expected = readFromString[MediaImport.Report](section.drop(section.indexOf("report: ") + 8).trim)
        val target = BuiltinImportOracleContract.targets(index % 11)
        val creator = Creator.Automated(
          Creator.Part.Known(Creator.Plugin.lift.parsed(described.info.plugin).toOption.get),
          Creator.Part.Known(Creator.Workflow("media-import")),
          Creator.Part.Known(Creator.Agent.Code),
          Creator.Part.Known(Creator.Surface.Internal)
        )
        val dryRun = if expected.dryRun == MediaImport.DryRun(literal = true) then CollectionImport.DryRun.Preview
        else CollectionImport.DryRun.Apply
        val query = ImportTarget.Query(
          described.info.provider.check,
          described.selection,
          Some(target),
          ImportTarget.Limit(20),
          ImportTarget.Refresh.Reuse,
          None
        )
        val selected = loaded(world.imports.targets(snapshot.candidates, query))
        val part = loaded(
          trace.providers
            .part(described.info.provider.check, selected, snapshot.context, dryRun, query.refresh, creator)
        )
        val pending = loaded(
          world.imports.targets(
            snapshot.candidates,
            ImportTarget.Query(query.provider, query.selection, None, query.limit, query.refresh, None)
          )
        )
        val report = new ImportReports(ServerAnswers(), ImportReports.Samples(20)).report(
          MediaJobs.Request(query, MediaJobs.Batch(3), dryRun, creator = creator, requester = creator),
          MediaJobs.Report(Vector(part)),
          described.rule,
          LicencePolicy.of(described.info.licences),
          snapshot.context,
          pending = MediaImport.Count.of(pending),
          MediaImport.Count(0)
        )
        assertEquals(
          readFromString[MediaImport.Report](normalized(writeToString(report))),
          expected,
          section.takeWhile(_ != '\n')
        )
        val originalTrace =
          section.drop(section.indexOf('\n') + 1).take(section.indexOf("report: ") - section.indexOf('\n') - 1)
        assertEquals(normalized(trace.take()), originalTrace)
        part.written.toVector.flatMap(_.saved).foreach { saved =>
          checked(saved.asset)
          assertEquals(saved.asset.provenance.creator, creator)
          val links = loaded(world.displays.links(saved.asset.uid))
          assertEquals(links.map(_.target), Vector(target))
          val originalLinks = rows("media_links").filter(row =>
            row("asset_uid")
              .flatMap(_.asString)
              .contains(s"asset:${described.info.provider.stored.shown}:${keyOf(saved.asset).shown}")
          )
          assertEquals(links.map(_.rank.shown), originalLinks.flatMap(_("rank")).map(writeToString(_)))
          assertEquals(
            links
              .map(link => readFromString[Json](writeToString(link.role.transformInto[Role])))
              .flatMap(_.asString),
            originalLinks.flatMap(_("role")).flatMap(_.asString)
          )
          assertEquals(links.flatMap(_.basis).map(_.shown), originalLinks.flatMap(_("basis")).flatMap(_.asString))
          assertEquals(links.flatMap(_.property).map(_.shown), originalLinks.flatMap(_("property")).flatMap(_.asString))
          assertEquals(links.flatMap(_.item).map(_.shown), originalLinks.flatMap(_("item")).flatMap(_.asString))
        }
        if dryRun == CollectionImport.DryRun.Preview then
          assertEquals(world.imports.checks(query.provider), Right(Vector.empty))
      }
      cases.map((section, _) => section.takeWhile(_ != ' ')).distinct.foreach { name =>
        val provider =
          loaded(trace.providers.resolve(ImportProvider.Name.lift.carried(Settings.Text.of(name)))).info.provider.check
        val actual = loaded(world.imports.checks(provider))
          .map(check => targetKey(check.target) -> (check.found.shown, check.qid.map(_.shown)))
          .toMap
        val expected = rows("media_checks")
          .filter(_("provider").flatMap(_.asString).contains(provider.shown))
          .map { row =>
            val target = row("target_type").flatMap(_.asString).get + ":" + row("target_id").flatMap(_.asString).get
            target -> (writeToString(row("found").get), row("qid").flatMap(_.asString))
          }
          .toMap
        assertEquals(actual, expected, provider.shown)
      }
      val categories = loaded(world.places.links(Place.Id("pleiades_570491")))
        .filter(_.scheme == Place.Link.Scheme("commons"))
      assertEquals(categories.map(_.externalId), Vector(Place.Link.ExternalId("Mycenae")))
      assertEquals(categories.map(_.importRef), Vector(Place.Link.ImportRef("Q132564")))
    }

  private def checked(asset: Asset): Unit =
    val (provider, key, page, original) = asset.origin match
      case Asset.Origin.Provider(provider, key, page, original) => (provider, key, page, original)
      case Asset.Origin.Source(_, _, _)                         => fail("expected a builtin provider picture")
    val expected = rows("assets")
      .find(row =>
        row("provider")
          .flatMap(_.asString)
          .contains(provider.shown) && row("uid").flatMap(_.asString).contains(s"asset:${provider.shown}:${key.shown}")
      )
      .getOrElse(fail(s"missing original $provider $key"))
    def text(name: String, actual: Option[String]): Unit =
      assertEquals(actual.map(normalized), expected(name).flatMap(_.asString), s"$provider $key $name")
    def number(name: String, actual: Option[String]): Unit =
      assertEquals(
        actual,
        expected(name).flatMap {
          case Json.Null => None
          case value     => Some(writeToString(value))
        },
        s"$provider $key $name"
      )
    text("name", Some(asset.figure.name.shown))
    text("mime", Some(asset.figure.mime.shown))
    text("sha256", Some(asset.figure.sha256.shown))
    text("license", asset.rights.statement.map(_.shown))
    text("license_url", asset.rights.url.map(_.shown))
    text("author", asset.rights.author.map(_.shown))
    text("credit", asset.rights.credit.map(_.shown))
    text("source_url", page.map(_.shown))
    text("original_url", original.map(_.shown))
    text("thumb_mime", asset.thumbnail.map(_.mime.shown))
    text(
      "geom",
      asset.geometry
        .flatMap(_.position)
        .map(point => s"POINT(${point.lon.shown} ${point.lat.shown})".replace(".0 ", " ").replace(".0)", ")"))
    )
    text(
      "period",
      asset.period.start.zip(asset.period.end).map((start, end) => s"[${start.rawValue},${end.rawValue + 1L})")
    )
    assertEquals(
      asset.kind,
      expected("kind")
        .flatMap(_.asString)
        .flatMap(
          Map(
            "figure" -> Asset.Kind.Figure,
            "photo" -> Asset.Kind.Photo,
            "map" -> Asset.Kind.Map,
            "plan" -> Asset.Kind.Plan,
            "scan" -> Asset.Kind.Scan
          ).get
        ),
      s"$provider $key kind"
    )
    assertEquals(asset.caption, None)
    text("thumbSha", Some(Bytes.sha256(asset.thumbnail.map(_.bytes).getOrElse(Bytes.from(Vector.empty))).shown))
    number("bytes", Some(Bytes.size(asset.figure.bytes).shown))
    number("width", asset.figure.width.map(_.shown))
    number("height", asset.figure.height.map(_.shown))
    number("thumb", asset.thumbnail.map(thumb => Bytes.size(thumb.bytes).shown))
    number("thumb_width", asset.thumbnail.flatMap(_.width).map(_.shown))
    number("thumb_height", asset.thumbnail.flatMap(_.height).map(_.shown))

  private def keyOf(asset: Asset): Asset.Key = asset.origin match
    case Asset.Origin.Provider(_, key, _, _) => key
    case Asset.Origin.Source(_, _, _)        => fail("expected a builtin provider key")

  private def rows(table: String): Vector[JsonObject] = BuiltinMediaFixture.sections
    .find(_.startsWith(table + " "))
    .getOrElse(fail(s"no original $table"))
    .linesIterator
    .filter(_.startsWith("{ "))
    .map(readFromString[Json](_))
    .flatMap(_.asObject)
    .toVector

  private def normalized(text: String): String =
    "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}".r.replaceAllIn(text, "UUID")

  private def targetKey(target: PictureTarget): String = target match
    case PictureTarget.Place(id)      => s"place:${id.shown}"
    case PictureTarget.Event(id)      => s"event:${id.shown}"
    case PictureTarget.Source(source) => s"source:${source.shown}"

object BuiltinImportOracleContract:
  private def targets: Vector[PictureTarget] = Vector(
    PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    PictureTarget.Event(PictureTarget.Id("fall_of_x")),
    PictureTarget.Event(PictureTarget.Id("battle_of_kadesh")),
    PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    PictureTarget.Place(PictureTarget.Id("geonames_146669")),
    PictureTarget.Place(PictureTarget.Id("geonames_146669")),
    PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    PictureTarget.Place(PictureTarget.Id("pleiades_757208100")),
    PictureTarget.Place(PictureTarget.Id("pleiades_697725")),
    PictureTarget.Place(PictureTarget.Id("geonames_357994")),
    PictureTarget.Place(PictureTarget.Id("pleiades_570491"))
  )
  private def sites = Vector(
    (
      PictureTarget.Id("pleiades_570491"),
      ImportSnapshot.Label("Mycenae"),
      Some(ImportCheck.Qid("Q132564")),
      Place.Point(Place.Lat(37.73), Place.Lon(22.756)),
      Some(Year(-1600L) -> Year(-1100L)),
      ImportTarget.Preference.Site
    ),
    (
      PictureTarget.Id("pleiades_697725"),
      ImportSnapshot.Label("Petra"),
      Some(ImportCheck.Qid("Q5788")),
      Place.Point(Place.Lat(30.33), Place.Lon(35.44)),
      Some(Year(-300L) -> Year(100L)),
      ImportTarget.Preference.Site
    ),
    (
      PictureTarget.Id("pleiades_757208100"),
      ImportSnapshot.Label("Zygouries"),
      None,
      Place.Point(Place.Lat(37.8), Place.Lon(22.85)),
      Some(Year(-3000L) -> Year(-1100L)),
      ImportTarget.Preference.Site
    ),
    (
      PictureTarget.Id("x_site"),
      ImportSnapshot.Label("X"),
      Some(ImportCheck.Qid("Q999")),
      Place.Point(Place.Lat(10.0), Place.Lon(10.0)),
      None,
      ImportTarget.Preference.Site
    ),
    (
      PictureTarget.Id("geonames_146669"),
      ImportSnapshot.Label("Cyprus"),
      Some(ImportCheck.Qid("Q229")),
      Place.Point(Place.Lat(35.0), Place.Lon(33.0)),
      Some(Year(-1200L) -> Year(-300L)),
      ImportTarget.Preference.Other
    ),
    (
      PictureTarget.Id("geonames_390903"),
      ImportSnapshot.Label("Greece"),
      Some(ImportCheck.Qid("Q41")),
      Place.Point(Place.Lat(39.0), Place.Lon(22.0)),
      Some(Year(-3000L) -> Year(-100L)),
      ImportTarget.Preference.Other
    ),
    (
      PictureTarget.Id("geonames_248816"),
      ImportSnapshot.Label("Jordan"),
      None,
      Place.Point(Place.Lat(31.0), Place.Lon(36.0)),
      Some(Year(-3000L) -> Year(2000L)),
      ImportTarget.Preference.Other
    ),
    (
      PictureTarget.Id("geonames_357994"),
      ImportSnapshot.Label("Egypt"),
      None,
      Place.Point(Place.Lat(26.0), Place.Lon(30.0)),
      Some(Year(-3100L) -> Year(-30L)),
      ImportTarget.Preference.Other
    ),
    (
      PictureTarget.Id("geonames_163843"),
      ImportSnapshot.Label("Syria"),
      None,
      Place.Point(Place.Lat(35.0), Place.Lon(38.0)),
      Some(Year(-3000L) -> Year(1500L)),
      ImportTarget.Preference.Other
    )
  )
  def snapshot: MediaJobs.Snapshot =
    val places = sites.map { (id, label, qid, point, span, preference) =>
      val period = span.map((start, end) => Period.from(start = start, end = end).toOption.get)
      val ids = MediaRecord.ExternalId.ofPlace(id).toVector
      val target = PictureTarget.Place(id)
      val name = Geocode.Key.ofLabel(Place.Label.lift.carried(label))
      (
        ImportTarget(
          target,
          qid,
          ImportTarget.Count(1),
          ImportTarget.Count(1),
          preference,
          ImportTarget.Mapped.Yes,
          ids.toSet
        ),
        MediaMatch.Place(id, Set(name), period),
        ImportSnapshot.Facts(label, qid, Some(point), period, ids)
      )
    }
    val events = Vector(
      (PictureTarget.Id("battle_of_kadesh"), ImportSnapshot.Label("Battle of Kadesh"), ImportCheck.Qid("Q203729")),
      (PictureTarget.Id("fall_of_x"), ImportSnapshot.Label("Fall of X"), ImportCheck.Qid("Q404"))
    ).map((id, label, qid) =>
      ImportTarget(
        PictureTarget.Event(id),
        Some(qid),
        ImportTarget.Count(0),
        ImportTarget.Count(0),
        ImportTarget.Preference.Other,
        ImportTarget.Mapped.Yes,
        Set.empty
      ) -> ImportSnapshot.Facts(label, Some(qid), None, None, Vector.empty)
    )
    MediaJobs.Snapshot(
      places.map(_._1) ++ events.map(_._1),
      CollectionImport.Context(
        places.map((target, matching, _) => target.target -> matching).toMap,
        places
          .flatMap((target, matching, _) => matching.keys.toVector.map(_ -> target.target.key))
          .groupMap(_._1)(_._2)
          .view
          .mapValues(_.toSet)
          .toMap,
        places
          .flatMap((target, _, facts) => facts.ids.map(_ -> target.target.key))
          .groupMap(_._1)(_._2)
          .view
          .mapValues(_.toSet)
          .toMap,
        places.map((target, _, facts) => target.target -> facts).toMap ++ events.map((target, facts) =>
          target.target -> facts
        )
      )
    )

  def locations: Map[PictureTarget, TargetFacts.Location] = snapshot.context.facts.map { (target, facts) =>
    target -> TargetFacts.Location(
      Asset.Period.from(start = facts.period.map(_.start), end = facts.period.map(_.end)).toOption.get,
      facts.point.map(Asset.Geometry.point)
    )
  }
