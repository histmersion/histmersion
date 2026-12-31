package com.histmersion
package server

import config.catalogue.EventsConfig
import config.plugins.PluginsConfig
import domain.catalogue.events.{CatalogueStanding, Event, EventImportService, EventJobs}
import domain.kernel.problem.Problems
import domain.kernel.time.Year
import kernel.Newtype
import kernel.boundary.text.Show.shown
import plugin.api.{
  CatalogueEvent,
  CatalogueQuery,
  EventCatalogue,
  Http as PluginHttp,
  Json,
  Latitude,
  Longitude,
  Registry,
  Text,
  Year as PluginYear
}
import util.http.Http
import util.nonempty.NonEmptyVector
import util.plugins.{Keyring, PluginSet}
import util.plugins.guard.{CatalogueCall, GrantedHttp, Guarded, PacedHttp}
import util.runtime.{Live, RateGate}

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*
import org.ekrich.config.ConfigFactory

import java.time.{Clock, Duration}
import java.util.concurrent.ConcurrentHashMap

final class RegisteredCatalogues(
    plugins: Live[PluginSet],
    guarded: Guarded,
    http: Http^,
    clock: Clock,
    settings: Live[EventsConfig.Wikidata]
) extends EventJobs.Catalogues:
  import RegisteredCatalogues.given

  private val gates = ConcurrentHashMap[(Registry.Id, EventCatalogue.RequestIntervalMs), RateGate]()

  override def withNames(records: Vector[Event.CatalogueRecord]): Vector[Event.CatalogueRecord] =
    val generation = plugins.current
    val configured = settings.current
    val fetched = for
      contribution <- generation.catalogues.find(_.id == Registry.Id("wikidata"))
      info <- generation.plugins.find(_.info.id == contribution.plugin).map(_.info)
      grants <- PluginsConfig.of(ConfigFactory.empty, Map.empty).grants(info, getClass.getClassLoader).toOption
    yield
      val keyring = Keyring(contribution.plugin)
      keyring.settle(generation)
      val interval = configured.apiIntervalMs.transformInto[EventCatalogue.RequestIntervalMs]
      val gate = gates.computeIfAbsent(
        (contribution.id, interval),
        _ => RateGate(clock, Duration.ofMillis(interval.plain.toLong))
      )
      val outbound = PacedHttp(GrantedHttp(grants, keyring, http), gate)
      val ids = records.flatMap(_.wikidata).distinct
      ids
        .grouped(configured.batch.shown.toInt.max(1))
        .flatMap { batch =>
          val url = RegisteredCatalogues.namesUrl(configured, batch.map(_.shown))
          outbound
            .get(url, Vector.empty)
            .toOption
            .flatMap(answer => Json.parse(answer.body.plain).toOption)
            .flatMap(RegisteredCatalogues.names)
            .toVector
            .flatMap(_.toVector)
        }
        .toMap
    val names: Map[String, Vector[CatalogueEvent.Names]] = fetched.fold(Map.empty)(identity)
    records.map(record =>
      record.wikidata
        .flatMap(id => names.get(id.shown))
        .fold(record)(added =>
          record
            .modify(_.names)
            .using(current =>
              (current ++ added.transformInto[Vector[Event.Names]])
                .filterNot(_.shown == record.label.shown)
                .distinct
            )
        )
    )

  private def catalogue(provider: Event.Catalogue): Either[Problems, CatalogueCall] =
    plugins.current.catalogues
      .find(_.id == Registry.Id.lift.carried(provider))
      .map(guarded.catalogue)
      .toRight(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(provider)))

  def registered(provider: Event.Catalogue): Option[EventJobs.Catalogues.Description] =
    catalogue(provider)
      .flatMap(_.describe)
      .toOption
      .map(info =>
        EventJobs.Catalogues.Description(
          floor = info.floorYear.flatMap(y => Year.fromLong(y.plain.toLong).toOption),
          each =
            if info.everyPartEachImport.plain then EventJobs.Catalogues.EachImport.EveryPart
            else EventJobs.Catalogues.EachImport.NewParts
        )
      )

  def parts(
      provider: Event.Catalogue,
      query: EventJobs.Catalogues.Query
  ): Either[Problems, Vector[EventImportService.Part]] =
    catalogue(provider)
      .flatMap(_.parts(RegisteredCatalogues.query(query)))
      .map(_.map(EventImportService.Part.lift.carried(_)))

  def read(
      provider: Event.Catalogue,
      part: EventImportService.Part,
      query: EventJobs.Catalogues.Query
  ): Either[Problems, EventJobs.Catalogues.Page] =
    val generation = plugins.current
    val id = Registry.Id.lift.carried(provider)
    for
      contribution <- generation.catalogues
        .find(_.id == id)
        .toRight(NonEmptyVector.one(Event.Problem.CatalogueUnavailable(provider)))
      info <- generation.plugins
        .find(_.info.id == contribution.plugin)
        .map(_.info)
        .toRight(NonEmptyVector.one(PluginSet.Problem.NotInstalled(contribution.plugin)))
      grants <- PluginsConfig.of(ConfigFactory.empty, Map.empty).grants(info, getClass.getClassLoader)
      called = guarded.catalogue(contribution)
      description <- called.describe
      keyring = Keyring(contribution.plugin)
      _ = keyring.settle(generation)
      gate = gates.computeIfAbsent(
        (id, description.requestIntervalMs),
        _ => RateGate(clock, Duration.ofMillis(description.requestIntervalMs.plain.toLong))
      )
      page <- called.read(
        EventCatalogue.ReadPart.lift.carried(part),
        RegisteredCatalogues.query(query),
        PacedHttp(GrantedHttp(grants, keyring, http), gate)
      )
      records = page.events.map(event =>
        called.checked(event, guarded.present).map(RegisteredCatalogues.record(provider, _))
      )
    yield EventJobs.Catalogues.Page(
      records = records.collect { case Right(record) => record },
      refused = records.collect { case Left(problems) => problems },
      next = page.next.map(EventImportService.Part.lift.carried(_))
    )

  def reread(record: Event.CatalogueRecord): Option[Event.CatalogueRecord] =
    catalogue(record.provider).toOption.flatMap { called =>
      called
        .reread(RegisteredCatalogues.stored(record))
        .toOption
        .flatten
        .flatMap(event => called.checked(event, guarded.present).toOption)
        .map(RegisteredCatalogues.record(record.provider, _))
    }

object RegisteredCatalogues:
  def described(plugins: Live[PluginSet], guarded: Guarded): CatalogueStanding.Registered = () =>
    val answers = plugins.current.catalogues.map { contribution =>
      guarded.catalogue(contribution).describe.map { info =>
        Event.CatalogueInfo(
          id = Event.CatalogueInfo.Id.lift.carried(contribution.id),
          title = Event.CatalogueInfo.Title.lift.carried(info.title),
          licence = Event.CatalogueInfo.Licence.lift.carried(info.licence),
          citation = Event.CatalogueInfo.Citation.lift.carried(info.citation),
          home = Event.CatalogueInfo.Home.lift.carried(info.home)
        )
      }
    }
    answers.collectFirst { case Left(problems) => problems }.toLeft(answers.collect { case Right(info) => info })

  private[server] def namesUrl(settings: EventsConfig.Wikidata, ids: Vector[String]): PluginHttp.Url =
    val languages = settings.languages.shown.split(",").toVector.map(_.trim).filter(_.nonEmpty)
    PluginHttp.Url.of(
      s"${settings.apiUrl.shown}?action=wbgetentities&format=json&formatversion=2&props=labels%7Caliases" +
        s"&languages=${Text.form(languages.mkString("|"))}&ids=${Text.form(ids.mkString("|"))}"
    )

  private[server] def names(json: Json): Option[Map[String, Vector[CatalogueEvent.Names]]] =
    json.asObject
      .filter(_("error").isEmpty)
      .map(document =>
        document("entities")
          .flatMap(_.asObject)
          .toVector
          .flatMap(_.fields)
          .map { (id, value) =>
            val labels = value.asObject.flatMap(_("labels")).flatMap(_.asObject).toVector.flatMap(_.fields.map(_._2))
            val aliases = value.asObject
              .flatMap(_("aliases"))
              .flatMap(_.asObject)
              .toVector
              .flatMap(_.fields.flatMap(_._2.asArray.toVector.flatten))
            id -> (labels ++ aliases)
              .flatMap(_.asObject.flatMap(_("value")).flatMap(_.asString))
              .map(_.trim)
              .filter(_.nonEmpty)
              .distinct
              .map(CatalogueEvent.Names.of)
          }
          .toMap
      )

  private given [From, To, A]
    => (from: Newtype.Lift[From, A, Pure], to: Newtype.Lift[To, A, Pure]) => Transformer[From, To]:
    def transform(value: From): To = to.rewrapped(value)

  private def query(query: EventJobs.Catalogues.Query): CatalogueQuery =
    query
      .into[CatalogueQuery]
      .withFieldComputed(_.from, _.from.map(y => PluginYear.of(y.rawValue.toInt)))
      .withFieldComputed(_.to, q => PluginYear.of(q.to.rawValue.toInt))
      .withFieldComputed(
        _.area,
        _.area.map(area =>
          (
            Longitude.lift.carried(area.minLon),
            Latitude.lift.carried(area.minLat),
            Longitude.lift.carried(area.maxLon),
            Latitude.lift.carried(area.maxLat)
          )
        )
      )
      .transform

  private def record(provider: Event.Catalogue, event: CatalogueEvent): Event.CatalogueRecord =
    event
      .into[Event.CatalogueRecord]
      .withFieldConst(_.provider, provider)
      .withFieldRenamed(_.id, _.providerId)
      .withFieldComputed(_.url, e => Some(Event.CatalogueRecord.Url.lift.carried(e.url)))
      .withFieldComputed(
        _.timeSpan,
        e =>
          Event.TimeSpan(
            notBefore = e.notBefore.flatMap(y => Year.fromLong(y.plain.toLong).toOption),
            beginBy = e.beginBy.flatMap(y => Year.fromLong(y.plain.toLong).toOption),
            endFrom = e.endFrom.flatMap(y => Year.fromLong(y.plain.toLong).toOption),
            notAfter = e.notAfter.flatMap(y => Year.fromLong(y.plain.toLong).toOption)
          )
      )
      .withFieldComputed(
        _.central,
        e => e.central.flatMap(y => Year.fromLong(y.plain.toLong).toOption).map(Event.Central.lift.carried(_))
      )
      .transform

  private def stored(record: Event.CatalogueRecord): CatalogueEvent =
    record
      .into[CatalogueEvent]
      .withFieldRenamed(_.providerId, _.id)
      .withFieldComputed(_.url, r => r.url.fold(CatalogueEvent.Url(""))(CatalogueEvent.Url.lift.carried(_)))
      .withFieldComputed(_.notBefore, r => r.timeSpan.notBefore.map(y => PluginYear.of(y.rawValue.toInt)))
      .withFieldComputed(_.beginBy, r => r.timeSpan.beginBy.map(y => PluginYear.of(y.rawValue.toInt)))
      .withFieldComputed(_.endFrom, r => r.timeSpan.endFrom.map(y => PluginYear.of(y.rawValue.toInt)))
      .withFieldComputed(_.notAfter, r => r.timeSpan.notAfter.map(y => PluginYear.of(y.rawValue.toInt)))
      .withFieldComputed(
        _.central,
        r => r.central.flatMap(Year.lift.parsed(_).toOption).map(y => PluginYear.of(y.rawValue.toInt))
      )
      .transform
