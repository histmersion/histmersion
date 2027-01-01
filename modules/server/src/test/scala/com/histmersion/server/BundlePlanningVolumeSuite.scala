package com.histmersion
package server

import config.catalogue.PlacesConfig
import config.data.{BundlesConfig, MergeConfig}
import config.settings.Layers
import domain.catalogue.gazetteer.GazetteerService
import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.acquisition.{AssessmentService, PostgresAssessmentRepository}
import domain.library.sources.Body
import domain.media.assets.Bytes
import domain.research.articles.{ArticleService, PostgresArticleRepository}
import kernel.Newtype
import util.data.exchange.{
  Bundle,
  BundleEncoding,
  Carried,
  Entry,
  ImportedBundles,
  Kind,
  ManifestEncoding,
  MergePlans,
  Report,
  Resolution,
  StoredBundles
}
import util.data.maintenance.Permit
import util.data.registry.Contribution
import util.database.{Instance, Schema, TestDatabase}
import util.identity.{Ids, Origin, OriginService, PostgresOriginRepository}
import util.nonempty.NonEmptyVector
import util.runtime.Live
import util.storage.{Files, Key, Location}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import munit.FunSuite
import scribe.Logger

import java.lang.management.{ManagementFactory, MemoryType}
import java.util.{Random, UUID}

import scala.concurrent.duration.FiniteDuration
import scala.jdk.CollectionConverters.*

final class BundlePlanningVolumeSuite extends FunSuite:
  override val munitTimeout: FiniteDuration = FiniteDuration(30, "min")

  private def accepted[A](value: Either[Problems, A]): A = value.fold(problems => fail(problems.toString), identity)

  test("planning a bundle whose records outweigh a quarter of the heap holds each record once, not once per stage"):
    given Granted.SettingsWrite = Granted.SettingsWrite(Principal.Local)
    val heap = Runtime.getRuntime.maxMemory
    val bodyChars = 24000
    val generated = BundlePlanningVolumeSuite.Generated(
      articles = (heap / 4 / (bodyChars * 2L)).toInt + 1,
      bodyChars = bodyChars,
      queue = 30000
    )
    assert(
      generated.recordBytes > heap / 4,
      s"the records (${generated.recordBytes.toString} bytes) must outweigh a quarter of the heap (${heap.toString})"
    )
    val (result, peak) = planned(generated)
    val plan = accepted(result).plan
    assertEquals(plan.problems, Vector.empty)
    assertEquals(plan.rows.count(_.line.kind == Kind.Article), generated.articles)
    assertEquals(plan.rows.count(_.line.kind == Kind.QueueItem), generated.queue)
    Logger.root.info(
      s"bundle planning volume: ${generated.articles.toString} articles of ${generated.bodyChars.toString} chars, " +
        s"${generated.queue.toString} work-list items, records ${generated.recordBytes.toString} bytes, " +
        s"heap limit ${heap.toString}, peak heap pools while planning ${peak.toString}"
    )

  private def planned(generated: BundlePlanningVolumeSuite.Generated)(using
      Granted.SettingsWrite
  ): (Either[Problems, ImportedBundles.Result], Long) =
    TestDatabase.scratch("bundle_planning_volume") { database =>
      TestDatabase.opened(database, Instance.Holder("bundle-planning-volume")) { opened =>
        val schema = accepted(opened.migrate())
        val config = Layers
          .of(LibraryOracleServer.bundled, Layers.UserFile.none, Map.empty)
          .fold(error => fail(error.toString), identity)
          .resolved
        val bundles = BundlesConfig.read(config).fold(error => fail(error.toString), identity)
        val merge = MergeConfig.read(config).fold(error => fail(error.toString), identity)
        val places = PlacesConfig.settings(config).fold(error => fail(error.toString), identity)
        val origins = OriginService(opened.transactor, PostgresOriginRepository())
        val here = accepted(origins.here())
        val sources = LibraryOracleServer.stored(opened, origin = here.id)
        val articles = ArticleService(opened.transactor, PostgresArticleRepository())
        val assessments = AssessmentService(opened.transactor, PostgresAssessmentRepository(), TestComposition.clock)
        val originals = Files.inMemory(Location.IngestOriginals)
        val site = Carried.Site(TestComposition.clock, Ids(TestComposition.clock, Random(89)), here.id)
        Files
          .temporary(Location.Bundles) {
            val files = summon[Files]
            val settings = bundles.modify(_.directory).setTo(files.path(Key.Root))
            val wiring = BundleWiring.live(
              Live.fixed(settings),
              Live.fixed(merge),
              DataComposition.dataRegistry,
              Vector(
                BundleWiring.automation(opened.transactor, opened.transactor, sources, articles, site),
                BundleWiring.catalogue(
                  opened.transactor,
                  opened.transactor,
                  sources,
                  settings.page,
                  GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm)
                ),
                BundleWiring.library(opened.transactor, assessments, originals, settings, Body.Length(4096)),
                BundleWiring.research(opened.transactor, opened.transactor, settings.chunk),
                BundleWiring.media(opened.transactor, opened.transactor, sources, articles, settings),
                BundleWiring.personal(opened.transactor, opened.transactor),
                BundleWiring.identity(opened.transactor)
              ),
              origins,
              opened.transactor,
              opened.transactor,
              schema,
              Permit(),
              TestComposition.clock,
              sources,
              assessments,
              originals,
              Body.Length(4096),
              Bytes.Limit(2097152),
              GazetteerService.ToleranceKm.lift.carried(places.pointToleranceKm),
              site
            )
            val exporter = StoredBundles(
              files,
              generated.source(schema),
              settings,
              schema,
              BundleEncoding.withManifests(ManifestEncoding()),
              TestComposition.clock
            )
            val exported = accepted(exporter.create(Bundle.Scope(None)))
            val pools =
              ManagementFactory.getMemoryPoolMXBeans.asScala.filter(pool => MemoryType.HEAP.equals(pool.getType))
            System.gc()
            pools.foreach(_.resetPeakUsage())
            val result = exporter.download(exported.sha256)(input =>
              wiring.imports.importFile(
                input,
                MergePlans.Resolutions(Resolution.empty.resolve, Resolution.empty.editions, Resolution.empty.bundle),
                merge,
                Report.Preview.Preview,
                Creator.unrecorded
              )
            )
            result -> pools.map(_.getPeakUsage.getUsed).sum
          }
          .fold(problems => fail(problems.toString), identity)
      }
    }

object BundlePlanningVolumeSuite:
  private val stamp = "2026-12-13T16:43:36.011899Z"
  private val creator = """{"kind":"manual","surface":"internal"}"""

  final class Generated(val articles: Int, val bodyChars: Int, val queue: Int):
    private val origin = UUID(0x01a27049be1f7496L, 0xaac4440754c795dbL)
    private val phrase = "Ἀθῆναι and the walls of Tiryns, ārya, ṛta; "

    def recordBytes: Long = articles.toLong * bodyChars * 2 + queue.toLong * 400

    private def uid(space: Long, index: Int): UUID = UUID(0x01a27049c3a5705dL + space, 0xacbb000000000000L + index)

    private def body(index: Int): String =
      val unit = phrase + (index % 97).toString + " "
      ("Volume " + index.toString + ". " + unit * (bodyChars / unit.length + 1)).take(bodyChars)

    private def articleRow(index: Int): Bundle.Row =
      val json = "{\"body\":\"" + body(index) + "\",\"creator\":" + creator + ",\"kind\":\"concept\",\"origin\":\"" +
        origin.toString + "\",\"regions\":[],\"slug\":\"zz-volume-" + index.toString +
        "\",\"tags\":[],\"title\":\"Volume " + index.toString + "\",\"uid\":\"" + uid(0L, index).toString +
        "\",\"updatedAt\":\"" + stamp + "\"}"
      Bundle.Row(Text.cursor(index), Text.payload(json), Vector.empty)

    private def queueRow(index: Int): Bundle.Row =
      val text = "Doe, The Lost Book of the Walls, volume " + index.toString + " " + "x" * 300
      val json = "{\"createdAt\":\"" + stamp + "\",\"creator\":" + creator + ",\"list\":\"acquire\",\"origin\":\"" +
        origin.toString + "\",\"status\":\"open\",\"text\":\"" + text + "\",\"uid\":\"" + uid(1L, index).toString +
        "\",\"updatedAt\":\"" + stamp + "\"}"
      Bundle.Row(Text.cursor(index), Text.payload(json), Vector.empty)

    def source(schema: Schema.Version): Bundle.Source = new Bundle.Source:
      def entries: Vector[(Contribution.Owner, Entry)] = DataComposition.dataRegistry.carried
      def metadata(scope: Bundle.Scope): Either[Problems, Bundle.Metadata] =
        val _ = scope
        Right(
          Bundle.Metadata(
            schema,
            Bundle.Instance(Id.of[Origin](origin), None),
            None,
            Bundle.Reference(
              places = Bundle.Reference.Count(0),
              placesDigest = None,
              periods = Bundle.Reference.Count(0),
              periodsDigest = None
            )
          )
        )
      def page(
          entry: Entry.Name,
          scope: Bundle.Scope,
          after: Option[Bundle.Cursor],
          size: Bundle.PageSize
      ): Either[Problems, Bundle.Page] =
        val _ = scope
        val (total, row) =
          if entry == Kind.Article.entry then (articles, articleRow)
          else if entry == Kind.QueueItem.entry then (queue, queueRow)
          else (0, queueRow)
        val start = after.fold(0)(cursor => Text.index(cursor) + 1)
        val rows = Bundle.PageSize.first(size, Vector.range(start, total)).map(row)
        val last = start + rows.size
        Right(Bundle.Page(rows, Option.when(last < total)(rows.lastOption.map(_.cursor)).flatten))
      def checked(entry: Entry, payload: Bundle.Payload, line: Bundle.File.Lines): Either[Problems, Bundle.References] =
        val _ = payload
        if entry.name == Kind.Article.entry || entry.name == Kind.QueueItem.entry then
          Right(Bundle.References(None, Vector.empty, Vector.empty))
        else Left(NonEmptyVector.one(Bundle.Refused.InvalidRecord(entry.name, line)))
      def consistent(
          scope: Bundle.Scope,
          metadata: Bundle.Metadata,
          files: Vector[Bundle.File]
      ): Either[Problems, Unit] =
        val _ = (scope, metadata, files)
        Right(())
      def blob[A](blob: Bundle.Blob)(work: (Bundle.Input^ -> Either[Problems, A])^): Either[Problems, A] =
        val _ = work
        Left(NonEmptyVector.one(Bundle.Refused.MissingBlob(blob.sha256)))

  private object Text extends Newtype[String, Pure]:
    def payload(json: String): Bundle.Payload = Bundle.Payload.lift.carried(carry(json))
    def cursor(index: Int): Bundle.Cursor =
      Bundle.Cursor.lift.carried(carry(index.toString.reverse.padTo(9, '0').reverse))
    def index(cursor: Bundle.Cursor): Int = unwrap(lift.carried(cursor)).toInt
