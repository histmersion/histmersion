package com.histmersion
package server

import api.media.imports.MediaImport
import domain.catalogue.gazetteer.Geocode
import domain.catalogue.places.Place
import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, Bytes, NewFigure, PictureTarget, TargetFacts}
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
import util.http.{Header, Response}

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8

abstract class BuiltinImportContract extends FunSuite:
  protected def fixture[A](use: MediaStoreContract.Fixture => A): A

  private def loaded[A](answer: Either[Problems, A]): A = answer.fold(problems => fail(problems.toString), identity)

  final private case class Run(report: MediaImport.Report, saved: Vector[Asset.Saved], urls: Vector[String])

  private def predicted(report: MediaImport.Report) = (
    report.provider,
    report.targets,
    report.items,
    report.statements,
    report.files,
    report.byLicence,
    report.byRole,
    report.rejected,
    report.updated,
    report.revoked,
    report.failed,
    report.batches,
    report.samples
  )

  private def picture(answer: Response): Boolean =
    answer.headers.contains(Header(Header.Name("content-type"), Header.Value("image/jpeg")))

  private def digest(bytes: Vector[Byte]): String = Bytes.sha256(Bytes.from(bytes)).shown

  private def thumbnailed: Vector[Byte] = Vector[Byte](-1, -40, -1) ++ "thumb:".getBytes(UTF_8).toVector

  test("each builtin collection's preview predicts its import and writes nothing; the import stores what it reports"):
    fixture { world =>
      given Granted.MediaWrite = Granted.MediaWrite(Principal.Local)
      given Granted.CatalogueWrite = Granted.CatalogueWrite(Principal.Local)
      given Granted.CatalogueRead = Granted.CatalogueRead(Principal.Local)
      given Creator = Creator.unrecorded
      val snapshot = BuiltinImportContract.snapshot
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
      val inputs = BuiltinMediaFixture.inputs
      def run(name: String, target: PictureTarget, dryRun: CollectionImport.DryRun): Run =
        val described = loaded(trace.providers.resolve(ImportProvider.Name.lift.carried(Settings.Text.of(name))))
        val creator = Creator.Automated(
          Creator.Part.Known(Creator.Plugin.lift.parsed(described.info.plugin).toOption.get),
          Creator.Part.Known(Creator.Workflow("media-import")),
          Creator.Part.Known(Creator.Agent.Code),
          Creator.Part.Known(Creator.Surface.Internal)
        )
        val query = ImportTarget.Query(
          described.info.provider.check,
          described.selection,
          Some(target),
          ImportTarget.Limit(20),
          ImportTarget.Refresh.Reuse,
          None
        )
        val everyTarget = ImportTarget.Query(query.provider, query.selection, None, query.limit, query.refresh, None)
        assert(loaded(world.imports.targets(snapshot.candidates, everyTarget)).exists(_.target == target), name)
        val selected = loaded(world.imports.targets(snapshot.candidates, query))
        val part = loaded(
          trace.providers
            .part(described.info.provider.check, selected, snapshot.context, dryRun, query.refresh, creator)
        )
        val pending = loaded(world.imports.targets(snapshot.candidates, everyTarget))
        val report = new ImportReports(ServerAnswers(), ImportReports.Samples(20)).report(
          MediaJobs.Request(query, MediaJobs.Batch(3), dryRun, creator = creator, requester = creator),
          MediaJobs.Report(Vector(part)),
          described.rule,
          LicencePolicy.of(described.info.licences),
          snapshot.context,
          pending = MediaImport.Count.of(pending),
          MediaImport.Count(0)
        )
        val urls = trace.take().linesIterator.filter(_.startsWith("GET ")).map(_.drop(4)).toVector
        val saved = part.written.toVector.flatMap(_.saved)
        saved.foreach(saved => assertEquals(saved.asset.provenance.creator, creator))
        if dryRun == CollectionImport.DryRun.Preview then
          assertEquals(report.dryRun, MediaImport.DryRun(literal = true), name)
          assertEquals((report.stored, report.linked), (MediaImport.Count(0), MediaImport.Count(0)), name)
          assertEquals(saved, Vector.empty, name)
          assertEquals(urls.filter(url => picture(BuiltinMediaFixture.answer(url, inputs))), Vector.empty, name)
          assertEquals(world.imports.checks(query.provider), Right(Vector.empty), name)
          assert(pending.exists(_.target == target), name)
        else
          assertEquals(report.dryRun, MediaImport.DryRun(literal = false), name)
          assert(!pending.exists(_.target == target), name)
          val check = loaded(world.imports.checks(query.provider)).find(_.target == target)
          assertEquals(check.map(_.found.shown), Some(report.stored.shown), name)
        Run(report, saved, urls)

      val cases = BuiltinImportContract.cases
      val previews = cases.map((name, target) => run(name, target, CollectionImport.DryRun.Preview))
      assertEquals(
        loaded(world.places.links(Place.Id("pleiades_570491"))).filter(_.scheme == Place.Link.Scheme("commons")),
        Vector.empty
      )
      val imports = cases.map((name, target) => run(name, target, CollectionImport.DryRun.Apply))
      cases.zip(previews.zip(imports)).foreach { case ((name, target), (preview, imported)) =>
        assertEquals(predicted(imported.report), predicted(preview.report), name)
        val inserted = imported.saved.filter(_.change == Asset.Saved.Change.Inserted).map(_.asset)
        assertEquals(imported.report.stored, MediaImport.Count.of(inserted), name)
        val links = inserted.flatMap(asset => loaded(world.displays.links(asset.uid)))
        assertEquals(imported.report.linked, MediaImport.Count.of(links), name)
        assert(links.forall(_.target == target), name)
        assertEquals(links.map(_.rank.shown).sorted, links.indices.map(_.toString).toVector.sorted, name)
        val served = imported.urls
          .map(url => digest(BuiltinMediaFixture.answer(url, inputs).body.toBytes.toVector))
          .toSet
        val allowed =
          imported.report.byLicence.filter(_.allowed == MediaImport.Flag(literal = true)).map(_.key.shown).toSet
        val facts = snapshot.context.facts(target)
        inserted.foreach { asset =>
          val about = s"$name ${asset.figure.name.shown}"
          assertEquals(Bytes.sha256(asset.figure.bytes).shown, asset.figure.sha256.shown, about)
          assert(served(asset.figure.sha256.shown), about)
          asset.thumbnail.foreach { thumb =>
            val converted =
              Bytes.vector(thumb.bytes).startsWith(thumbnailed) && thumb.width == Some(NewFigure.Width(330))
            assert(converted || served(Bytes.sha256(thumb.bytes).shown), about)
          }
          assert(asset.rights.statement.exists(statement => allowed(statement.shown)), about)
          target match
            case PictureTarget.Place(_) =>
              assertEquals(
                asset.geometry.flatMap(_.position),
                facts.point.map(Asset.Geometry.point).flatMap(_.position),
                about
              )
              assertEquals(asset.period.start, facts.period.map(_.start), about)
              assertEquals(asset.period.end, facts.period.map(_.end), about)
            case PictureTarget.Event(_) | PictureTarget.Source(_) =>
              assertEquals((asset.geometry, asset.period.start), (None, None), about)
        }
      }
      assert(imports.exists(_.saved.nonEmpty))
      val categories = loaded(world.places.links(Place.Id("pleiades_570491")))
        .filter(_.scheme == Place.Link.Scheme("commons"))
      assertEquals(categories.map(_.externalId), Vector(Place.Link.ExternalId("Mycenae")))
      assertEquals(categories.map(_.importRef), Vector(Place.Link.ImportRef("Q132564")))
    }

object BuiltinImportContract:
  def cases: Vector[(String, PictureTarget)] = Vector(
    "wikidata" -> PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    "wikidata" -> PictureTarget.Event(PictureTarget.Id("fall_of_x")),
    "depicts" -> PictureTarget.Event(PictureTarget.Id("battle_of_kadesh")),
    "met" -> PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    "cleveland" -> PictureTarget.Place(PictureTarget.Id("geonames_146669")),
    "aic" -> PictureTarget.Place(PictureTarget.Id("geonames_146669")),
    "loc" -> PictureTarget.Place(PictureTarget.Id("pleiades_570491")),
    "pleiades" -> PictureTarget.Place(PictureTarget.Id("pleiades_757208100")),
    "opencontext" -> PictureTarget.Place(PictureTarget.Id("pleiades_697725")),
    "smithsonian" -> PictureTarget.Place(PictureTarget.Id("geonames_357994")),
    "europeana" -> PictureTarget.Place(PictureTarget.Id("pleiades_570491"))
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
