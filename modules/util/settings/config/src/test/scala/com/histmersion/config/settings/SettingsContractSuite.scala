package com.histmersion
package config.settings

import util.settings.{Catalogue, Setting}

import munit.FunSuite
import org.ekrich.config.{Config, ConfigFactory}

import scala.jdk.CollectionConverters.*

final class SettingsContractSuite extends FunSuite:
  private val bundled = ReferenceConf.bundled(getClass.getClassLoader).catalogue

  private val added: List[String] = List(
    "histmersion.db.instance-lock-space",
    "histmersion.db.instance-lock-server",
    "histmersion.backups.restore-timeout-seconds",
    "histmersion.backups.restore-jobs",
    "histmersion.log.list-limit",
    "histmersion.log.max-list-limit",
    "histmersion.data.credits",
    "histmersion.bundles.page-size",
    "histmersion.bundles.chunk-bytes",
    "histmersion.bundles.max-bytes",
    "histmersion.bundles.record-bytes",
    "histmersion.bundles.manifest-bytes",
    "histmersion.merge-history.list-limit",
    "histmersion.merge-history.ledger-limit",
    "histmersion.merge-history.queue-label-chars",
    "histmersion.merge.minhash-seed",
    "histmersion.limits.job-list",
    "histmersion.limits.activity-list",
    "histmersion.limits.coverage-reason-chars",
    "histmersion.limits.article-versions",
    "histmersion.limits.article-summary-chars",
    "histmersion.limits.graph.depth",
    "histmersion.limits.graph.max-depth",
    "histmersion.personal.list-limit",
    "histmersion.personal.note-length",
    "histmersion.ui.tiles-muted",
    "histmersion.ui.place-search-letters",
    "histmersion.ui.published.min",
    "histmersion.ui.published.max",
    "histmersion.ui.doi-resolver",
    "histmersion.ui.page-width",
    "histmersion.ui.theme",
    "histmersion.media.max-redirects",
    "histmersion.media.thumbnail-timeout-seconds",
    "histmersion.media.image.input-bytes",
    "histmersion.media.image.input-pixels",
    "histmersion.media.image.output-pixels",
    "histmersion.media.image.output-bytes",
    "histmersion.media.card-pictures",
    "histmersion.events.corrections-limit",
    "histmersion.events.full-set-max",
    "histmersion.events.citing-articles",
    "histmersion.events.catalogues",
    "histmersion.acquire.landing.max-head-bytes",
    "histmersion.acquire.download.max-bytes",
    "histmersion.acquire.candidates.stored-authors",
    "histmersion.acquire.candidates.abstract-chars",
    "histmersion.auth.session-hours",
    "histmersion.people.roles.owner",
    "histmersion.people.roles.reader",
    "histmersion.people.roles.anonymous",
    "histmersion.cli.follow-poll-millis",
    "histmersion.cli.follow-backoff-seconds",
    "histmersion.cli.follow-failed-polls",
    "histmersion.cli.plugins.command-minutes",
    "histmersion.cli.plugins.command-output-bytes",
    "histmersion.cli.plugins.command-grace-millis",
    "histmersion.places.search-candidates",
    "histmersion.places.shape-cache-bytes",
    "histmersion.periods.min-year",
    "histmersion.periods.max-year",
    "histmersion.agents.system-roles.managers.permissions",
    "histmersion.agents.system-roles.library-housework.permissions",
    "histmersion.agents.system-roles.research-kinds.permissions",
    "histmersion.agents.system-roles.autopilot.permissions",
    "histmersion.agents.system-roles.housekeeping.permissions",
    "histmersion.agents.providers.codex.vacuum-seconds",
    "histmersion.agents.runtimes.plugin-homepage",
    "histmersion.agents.runtimes.plugin-author",
    "histmersion.agents.runtimes.opencode-schema",
    "histmersion.agents.budgets.call-overhead-tokens",
    "histmersion.agents.run-facet-values",
    "histmersion.agents.run-documents.integer-digits",
    "histmersion.agents.run-documents.fractional-digits",
    "histmersion.agents.run-documents.max-bytes",
    "histmersion.agents.lease.ttl-seconds",
    "histmersion.agents.lease.renew-every-seconds",
    "histmersion.agents.lease.stop-grace-seconds",
    "histmersion.agents.step.probe-answer-chars",
    "histmersion.agents.step.previous-answer-chars",
    "histmersion.agents.step.retry-points",
    "histmersion.agents.state.number-digits",
    "histmersion.agents.state.max-bytes",
    "histmersion.agents.run-tokens.grace-seconds",
    "histmersion.agents.review.backlog-chars",
    "histmersion.agents.approvals.list-limit",
    "histmersion.agents.approvals.list-most",
    "histmersion.agents.approvals.note-limit",
    "histmersion.agents.approvals.auto-wait",
    "histmersion.agents.approvals.auto.per-tick",
    "histmersion.agents.infer-filter.cited-shown",
    "histmersion.agents.infer-filter.excerpt-chars",
    "histmersion.agents.seed.vocabulary",
    "histmersion.agents.seed.overlap-sources",
    "histmersion.agents.watchdog.stall-grace-minutes",
    "histmersion.runtime.postgres.start-seconds",
    "histmersion.runtime.postgres.stop-seconds",
    "histmersion.basemap.fetch-hosts",
    "histmersion.basemap.sampling.max-pixels",
    "histmersion.basemap.sampling.decoded-cache-entries",
    "histmersion.basemap.sampling.rendered-cache-entries",
    "histmersion.basemap.sampling.ancestor-levels",
    "histmersion.basemap.labels.max-features",
    "histmersion.basemap.labels.max-tiles",
    "histmersion.basemap.labels.max-generated-mb",
    "histmersion.basemap.labels.estimated-bytes",
    "histmersion.basemap.bathymetry.max-tiles",
    "histmersion.basemap.bathymetry.estimated-tile-bytes",
    "histmersion.basemap.bathymetry.gebco.header-bytes",
    "histmersion.basemap.bathymetry.gebco.max-rows",
    "histmersion.basemap.bathymetry.gebco.max-grids",
    "histmersion.basemap.bathymetry.gebco.row-cache-mb",
    "histmersion.http.user-agent",
    "histmersion.http.stream-chunk-bytes",
    "histmersion.http.stream-head-bytes",
    "histmersion.http.connect-timeout-seconds",
    "histmersion.http.read-timeout-seconds",
    "histmersion.plugin-host.call-seconds",
    "histmersion.plugin-host.secret-variables",
    "histmersion.plugin-host.tools.calibredb.time",
    "histmersion.plugin-host.tools.calibredb.output",
    "histmersion.plugin-host.tools.calibredb.grace",
    "histmersion.plugin-host.tools.sqlite3.time",
    "histmersion.plugin-host.tools.sqlite3.output",
    "histmersion.plugin-host.tools.sqlite3.grace",
    "histmersion.plugin-host.runtimes.output",
    "histmersion.plugin-host.runtimes.diagnostics",
    "histmersion.plugin-host.runtimes.drain",
    "histmersion.plugin-host.runtimes.grace",
    "histmersion.plugin-host.runtimes.inherit",
    "histmersion.plugin-host.launches.time",
    "histmersion.plugin-host.launches.output",
    "histmersion.plugin-host.launches.diagnostics",
    "histmersion.plugin-host.launches.drain",
    "histmersion.plugin-host.launches.grace"
  )

  private val withoutDefault: List[String] = List("histmersion.db.url")

  private val changedDefaults: Map[String, String] = Map("histmersion.ui.map-tiles.undated-kept-zoom" -> "7")

  private val flagsNotCredentials: Map[String, String] = Map(
    "histmersion.agents.providers.claude-code.use-api-key" -> "false",
    "histmersion.agents.providers.codex.use-api-key" -> "false"
  )

  private val environment: Map[String, String] = Map(
    "histmersion.media.covers.size" -> "HISTMERSION_MEDIA_OPEN_LIBRARY_SIZE",
    "histmersion.media.covers.thumb-size" -> "HISTMERSION_MEDIA_OPEN_LIBRARY_THUMB_SIZE",
    "histmersion.media.illustrations.min-side" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_MIN_SIDE",
    "histmersion.media.illustrations.min-area" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_MIN_AREA",
    "histmersion.media.illustrations.max-aspect" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_MAX_ASPECT",
    "histmersion.media.illustrations.max-refs" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_MAX_REFS",
    "histmersion.media.illustrations.early-pages" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_EARLY_PAGES",
    "histmersion.media.illustrations.page-scan-min" -> "HISTMERSION_MEDIA_ILLUSTRATIONS_PAGE_SCAN_MIN"
  )

  private val catalogue: Catalogue =
    Catalogue(bundled.settings.filterNot(setting => added.contains(text(setting.key))), bundled.docs)

  final private case class Expected(
      key: String,
      section: String,
      kind: String,
      doc: String,
      default: Option[String],
      variable: Option[String],
      restart: Option[String],
      credential: Option[String]
  )

  private val snapshot: Config =
    val stream = getClass.getClassLoader.getResourceAsStream("settings.json")
    try ConfigFactory.parseString(String(stream.readAllBytes(), "UTF-8"))
    finally stream.close()

  private def optional(field: Config, path: String): Option[String] =
    Option.unless(field.getIsNull(path))(field.getString(path))

  private val sections: List[Config] = snapshot.getConfigList("sections").asScala.toList

  private val expected: List[Expected] =
    sections.flatMap(_.getConfigList("fields").asScala.toList).map { field =>
      Expected(
        key = field.getString("key"),
        section = field.getString("section"),
        kind = field.getString("kind"),
        doc = field.getString("doc"),
        default = changedDefaults
          .get(field.getString("key"))
          .orElse(flagsNotCredentials.get(field.getString("key")))
          .orElse(optional(field, "default").filterNot(_ => withoutDefault.contains(field.getString("key")))),
        variable = environment.get(field.getString("key")).orElse(optional(field, "envVar")),
        restart = optional(field, "restart"),
        credential =
          Option.unless(field.getIsNull("credential") || flagsNotCredentials.contains(field.getString("key")))(
            field.getString("credential.rule")
          )
      )
    }

  private def wire(kind: Setting.Kind): String = kind match
    case Setting.Kind.Text   => "text"
    case Setting.Kind.Number => "number"
    case Setting.Kind.Flag   => "flag"
    case Setting.Kind.Items  => "list"
    case Setting.Kind.Any    => "any"

  private def wire(credential: Setting.Credential): String = credential match
    case Setting.Credential.FromEnvironment => "environment"
    case Setting.Credential.Reference       => "reference"

  private def text[T](value: T): String = value.toString

  private def reason(setting: Setting): Option[String] = setting.change match
    case Setting.Change.SetOnce(reason) => Some(reason.toString)
    case Setting.Change.Rebuilt         => None

  private def actual(setting: Setting, restart: Option[String]): Expected =
    Expected(
      key = text(setting.key),
      section = text(setting.section),
      kind = wire(setting.kind),
      doc = setting.doc.fold("")(text),
      default = setting.default.map(text),
      variable = setting.variable.map(text),
      restart = restart,
      credential = setting.credential.map(wire)
    )

  test("settings.json: every setting of the current app, in its order and section"):
    assertEquals(catalogue.settings.map(setting => text(setting.key)).toList, expected.map(_.key))
    assertEquals(catalogue.sections.map(section => text(section.id)).toList, sections.map(_.getString("id")))

  test("the settings the new app adds are exactly those migration.md §6 lists, each documented with a variable"):
    assertEquals(added.distinct, added)
    val master = expected.map(_.key).toSet
    assertEquals(bundled.settings.map(setting => text(setting.key)).filterNot(master.contains).toList, added)
    bundled.settings.filter(setting => added.contains(text(setting.key))).foreach { setting =>
      assert(setting.doc.isDefined, text(setting.key))
      assert(setting.variable.isDefined, text(setting.key))
      assert(setting.default.isDefined, text(setting.key))
    }

  test("IIIF budgets are numeric, documented, noncredential settings rebuilt on reload"):
    val budgets = List(
      ("input-bytes", "largest encoded IIIF source in bytes", "16777216", "HISTMERSION_MEDIA_IMAGE_INPUT_BYTES"),
      ("input-pixels", "most decoded pixels in an IIIF source", "40000000", "HISTMERSION_MEDIA_IMAGE_INPUT_PIXELS"),
      ("output-pixels", "most pixels in a resized IIIF image", "16000000", "HISTMERSION_MEDIA_IMAGE_OUTPUT_PIXELS"),
      ("output-bytes", "largest encoded IIIF response in bytes", "16777216", "HISTMERSION_MEDIA_IMAGE_OUTPUT_BYTES")
    )
    budgets.foreach { (leaf, doc, default, variable) =>
      val key = s"histmersion.media.image.$leaf"
      val setting = bundled.settings.find(setting => text(setting.key) == key).getOrElse(fail(key))
      assertEquals(
        actual(setting, reason(setting)),
        Expected(
          key = key,
          section = "media",
          kind = "number",
          doc = doc,
          default = Some(default),
          variable = Some(variable),
          restart = None,
          credential = None
        )
      )
    }

  test("merge history defaults are numeric, documented, noncredential settings rebuilt on reload"):
    val defaults = List(
      ("list-limit", "default number of merge histories listed", "50", "HISTMERSION_MERGE_HISTORY_LIST_LIMIT"),
      (
        "ledger-limit",
        "default number of merge ledger entries returned",
        "200",
        "HISTMERSION_MERGE_HISTORY_LEDGER_LIMIT"
      ),
      (
        "queue-label-chars",
        "Unicode characters retained from queue text in ledger labels",
        "60",
        "HISTMERSION_MERGE_HISTORY_QUEUE_LABEL_CHARS"
      )
    )
    defaults.foreach { (leaf, doc, default, variable) =>
      val key = s"histmersion.merge-history.$leaf"
      val setting = bundled.settings.find(setting => text(setting.key) == key).getOrElse(fail(key))
      assertEquals(
        actual(setting, reason(setting)),
        Expected(
          key = key,
          section = "merge-history",
          kind = "number",
          doc = doc,
          default = Some(default),
          variable = Some(variable),
          restart = None,
          credential = None
        )
      )
    }

  test("the defaults the new app drops are exactly those migration.md §6 lists: settings.json has one, the app none"):
    val dropped = sections
      .flatMap(_.getConfigList("fields").asScala.toList)
      .filter(field => !field.getIsNull("default"))
      .map(_.getString("key"))
      .filter(key => bundled.settings.find(setting => text(setting.key) == key).exists(_.default.isEmpty))
    assertEquals(dropped, withoutDefault)

  test("settings.json: each setting's kind, documentation, default, variable and credential rule"):
    catalogue.settings.toList.zip(expected).foreach { (setting, wanted) =>
      assertEquals(actual(setting, wanted.restart), wanted, wanted.key)
    }

  test("settings.json: exactly the settings it marks set-once need a restart, one reason per sentence"):
    val reasons = catalogue.settings.toList.zip(expected).collect {
      case (setting, Expected(_, _, _, _, _, _, Some(sentence), _)) => sentence -> reason(setting)
    }
    assertEquals(reasons.size, expected.count(_.restart.isDefined))
    assert(reasons.forall(_._2.isDefined), reasons.toString)
    assertEquals(reasons.groupMap(_._1)(_._2).values.map(_.distinct.size).toSet, Set(1))
    assertEquals(catalogue.settings.count(_.change != Setting.Change.Rebuilt), reasons.size)

  test("settings.json: each section's documentation"):
    sections.foreach { section =>
      val id = section.getString("id")
      val found = catalogue.sections.find(candidate => text(candidate.id) == id).flatMap(_.doc).fold("")(text)
      assertEquals(found, section.getString("doc"), id)
    }

  test("a key's leaf and prefix are read by segment"):
    assertEquals(Setting.Key("histmersion.db.password").leaf, Setting.Key("password"))
    assertEquals(
      Setting.Key("histmersion.runtime.pg-port").under(Setting.Key("histmersion.runtime")),
      Setting.Placement.Inside
    )
    assertEquals(
      Setting.Key("histmersion.runtimes").under(Setting.Key("histmersion.runtime")),
      Setting.Placement.Outside
    )
    assertEquals(
      Catalogue.credential(Setting.Key("histmersion.plugins.x.token"), Setting.Kind.Text),
      Some(Setting.Credential.Reference)
    )

  test("a switch whose name ends like a secret is a flag anyone may write, its default shown"):
    flagsNotCredentials.foreach { (key, default) =>
      val setting = bundled.settings.find(setting => text(setting.key) == key).getOrElse(fail(key))
      assertEquals(
        (setting.kind, setting.credential, setting.default.map(text)),
        (Setting.Kind.Flag, None, Some(default))
      )
    }
