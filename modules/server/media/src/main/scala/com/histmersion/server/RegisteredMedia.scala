package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.kernel.rights.Licence
import domain.kernel.time.{Period, Year}
import domain.media.assets.{Asset, NewFigure, PictureTarget}
import domain.media.imports.{
  CollectionImport,
  ImportProvider,
  ImportProviders,
  ImportTarget,
  ImportTransport,
  LicencePolicy,
  MediaHttp,
  MediaImporter,
  MediaRecord,
  MediaRequests,
  MediaStore,
  PluginCollection,
  PluginRenditions
}
import kernel.Newtype
import plugin.api.{
  GazetteerRef,
  Latitude,
  Longitude,
  MediaCollection,
  MediaEvent,
  MediaMatchRule,
  MediaPlace,
  MediaTarget,
  Period as SpiPeriod,
  Plugin,
  Registry,
  WikidataId,
  Year as SpiYear
}
import util.http.{Http, Response}
import util.nonempty.NonEmptyVector
import util.plugins.{Keyring, PluginSet}
import util.plugins.guard.{GrantedHttp, Guarded, MediaCall, PluginCall}
import util.runtime.{Live, RateGate}

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import java.time.{Clock, Duration}
import java.util.concurrent.ConcurrentHashMap

final class RegisteredMedia(
    plugins: Live[PluginSet],
    configuration: PluginSet.Configuration,
    loader: ClassLoader,
    guarded: Guarded,
    http: Http^,
    clock: Clock,
    store: MediaStore,
    policies: ImportProvider -> Either[Problems, Licence.AllowList],
    largest: PluginRenditions.Limit,
    requests: Live[MediaRequests],
    waiting: MediaHttp.Wait,
    thumbnails: NewFigure.Thumbnails^
) extends ImportProviders:
  import RegisteredMedia.*

  private val gates = ConcurrentHashMap[Registry.Id, Pace]()

  private def generation: PluginSet = plugins.current

  private def pacing(provider: Registry.Id, declared: Duration): ImportTransport.Pacing =
    val shared = gates
    val time = clock
    new ImportTransport.Pacing:
      def enter(settings: MediaRequests): Unit =
        val interval = ImportTransport.gap(settings, declared)
        shared
          .compute(
            provider,
            (_, previous) =>
              Option(previous)
                .filter(_.interval.compareTo(interval) == 0)
                .getOrElse(Pace(interval, RateGate(time, interval)))
          )
          .gate
          .enter()

  def list: Either[Problems, Vector[ImportProvider.Info]] =
    providers.flatMap(_.foldLeft[Either[Problems, Vector[ImportProvider.Info]]](Right(Vector.empty)) {
      (before, described) =>
        for
          found <- before
          next <- information(described)
        yield found :+ next
    })

  private def information(described: Description): Either[Problems, ImportProvider.Info] =
    policies(described.provider).map { policy =>
      ImportProvider.Info(
        provider = described.provider,
        title = ImportProvider.Text.lift.carried(described.metadata.title),
        description = ImportProvider.Text.lift.carried(described.metadata.description),
        plugin = ImportProvider.Text.lift.carried(described.plugin),
        subjects = if described.metadata.asks == Set(MediaTarget.Places) then ImportProvider.Subjects.Places
        else if described.metadata.asks == Set(MediaTarget.Events) then ImportProvider.Subjects.Events
        else ImportProvider.Subjects.Both,
        origin = ImportProvider.origin(described.provider.name),
        licences = policy
      )
    }

  def resolve(name: ImportProvider.Name): Either[Problems, ImportProvider.Resolved] =
    for
      described <- describe(name)
      contribution <- generation.media
        .find(_.id == Registry.Id.lift.carried(described.provider.name))
        .toRight(NonEmptyVector.one(ImportProvider.Problem.Unavailable(described.provider.name)))
      _ <- guarded.media(contribution).check
      info <- information(described)
      matching <- rule(described.metadata.matchRule, described.plugin)
    yield ImportProvider.Resolved(info, described.selection, matching)

  def providers: Either[Problems, Vector[Description]] =
    ImportProvider
      .ordered(generation.media.map(entry => ImportProvider.Name.lift.carried(entry.id)))
      .foldLeft[Either[Problems, Vector[Description]]](Right(Vector.empty)) { (before, provider) =>
        for
          found <- before
          next <- describe(provider.name)
        yield found :+ next
      }

  def describe(name: ImportProvider.Name): Either[Problems, Description] =
    val provider = ImportProvider.of(name)
    val known = ImportProvider.known(generation.media.map(entry => ImportProvider.Name.lift.carried(entry.id)))
    val missing =
      if known.exists(_.name == provider.name) then ImportProvider.Problem.Unavailable(provider.name)
      else ImportProvider.Problem.Unknown(provider.name, known.map(_.name))
    for
      contribution <- generation.media
        .find(_.id == Registry.Id.lift.carried(provider.name))
        .toRight(NonEmptyVector.one(missing))
      description <- guarded.media(contribution).describe
    yield Description(provider, contribution.plugin, description, selection(description))

  def part(
      provider: Asset.Provider,
      targets: Vector[ImportTarget],
      context: CollectionImport.Context,
      dryRun: CollectionImport.DryRun,
      refresh: ImportTarget.Refresh,
      creator: Creator
  )(using Granted.MediaWrite): Either[Problems, CollectionImport.Report] =
    val set = generation
    for
      described <- describe(ImportProvider.Name.lift.carried(provider))
      contribution <- set.media
        .find(_.id == Registry.Id.lift.carried(described.provider.name))
        .toRight(NonEmptyVector.one(ImportProvider.Problem.Unavailable(described.provider.name)))
      info <- set.plugins
        .find(_.info.id == contribution.plugin)
        .map(_.info)
        .toRight(NonEmptyVector.one(PluginSet.Problem.NotInstalled(contribution.plugin)))
      grants <- configuration.grants(info, loader)
      policy <- policies(described.provider)
      rule <- rule(described.metadata.matchRule, contribution.plugin)
      latest <- described.metadata.latestYear
        .fold[Either[Problems, Option[Year]]](Right(None))(year => domainYear(year, contribution.plugin).map(Some(_)))
      facts <- facts(targets, context, contribution.plugin)
      keyring = Keyring(contribution.plugin)
      _ = keyring.settle(set)
      pace = pacing(contribution.id, Duration.ofMillis(described.metadata.requestIntervalMs.plain.toLong))
      transport = ImportTransport(requests, pace, clock, waiting)
      called = guarded.media(contribution)
      metadataHttp = GrantedHttp(
        grants,
        keyring,
        http,
        diagnostics = GrantedHttp.Diagnostics.Missing,
        transport = transport
      )
      renditionHttp = GrantedHttp(
        grants,
        keyring,
        http,
        Some(Response.Largest.lift.carried(largest)),
        transport = transport
      )
      collection = PluginCollection(
        contribution.plugin,
        called,
        described.metadata,
        metadataHttp,
        facts,
        new PluginRenditions(
          called,
          described.provider.stored,
          renditionHttp,
          largest,
          if described.metadata.matchRule == MediaMatchRule.Own then PluginRenditions.Fallback.None
          else PluginRenditions.Fallback.Converter,
          thumbnails,
          described.metadata.matchRule
        )
      )
      importer = MediaImporter(
        rule,
        LicencePolicy.of(policy),
        MediaImporter.Limit.lift.carried(described.metadata.perPlace),
        latest
      )
      report <- CollectionImport(
        importer,
        collection,
        store,
        provider = described.provider.stored,
        checkProvider = described.provider.check
      )
        .run(targets, context, dryRun, refresh, creator)
    yield report

object RegisteredMedia:
  final private class Pace(val interval: Duration, val gate: RateGate)
  final case class Description(
      provider: ImportProvider,
      plugin: Plugin.Info.Id,
      metadata: MediaCall.Description,
      selection: ImportTarget.Selection
  )

  private given [From, To, A]
    => (from: Newtype.Lift[From, A, Pure], to: Newtype.Lift[To, A, Pure]) => Transformer[From, To]:
    def transform(value: From): To = to.rewrapped(value)

  private def selection(description: MediaCall.Description): ImportTarget.Selection =
    description.placesCarrying match
      case Some(scheme) => ImportTarget.Selection.Carrying(MediaRecord.ExternalId.Scheme.lift.carried(scheme))
      case None if description.asks == Set(MediaTarget.Events) => ImportTarget.Selection.Events
      case None                                                =>
        description.matchRule match
          case MediaMatchRule.Own => ImportTarget.Selection.Wikidata
          case MediaMatchRule.Museum | MediaMatchRule.Map(_) | MediaMatchRule.PlaceIds(_) =>
            ImportTarget.Selection.Places

  private def invalidYear(plugin: Plugin.Info.Id): Problems =
    NonEmptyVector.one(PluginCall.Problem.Failed(plugin, Plugin.Failure.Invalid(Plugin.Failure.Field("year"))))

  private def domainYear(year: SpiYear, plugin: Plugin.Info.Id): Either[Problems, Year] =
    Year.fromLong(year.plain.toLong).left.map(_ => invalidYear(plugin))

  private def rule(value: MediaMatchRule, plugin: Plugin.Info.Id): Either[Problems, MediaImporter.Rule] = value match
    case MediaMatchRule.Own              => Right(MediaImporter.Rule.Own)
    case MediaMatchRule.Museum           => Right(MediaImporter.Rule.Museum)
    case MediaMatchRule.Map(maximum)     => domainYear(maximum, plugin).map(MediaImporter.Rule.Map.apply)
    case MediaMatchRule.PlaceIds(deeper) =>
      Right(MediaImporter.Rule.PlaceIds(deeper.map(MediaRecord.Geography.Field.lift.carried(_))))

  private def period(value: Option[Period], plugin: Plugin.Info.Id): Either[Problems, Option[SpiPeriod]] =
    value.fold[Either[Problems, Option[SpiPeriod]]](Right(None)) { span =>
      if !span.start.signed.isValidInt || !span.end.signed.isValidInt then Left(invalidYear(plugin))
      else
        SpiPeriod
          .from(start = SpiYear.of(span.start.rawValue.toInt), end = SpiYear.of(span.end.rawValue.toInt))
          .left
          .map(failure => NonEmptyVector.one(PluginCall.Problem.Failed(plugin, failure)))
          .map(Some(_))
    }

  private def facts(
      targets: Vector[ImportTarget],
      context: CollectionImport.Context,
      plugin: Plugin.Info.Id
  ): Either[Problems, PluginCollection.Facts] =
    targets.foldLeft[Either[Problems, PluginCollection.Facts]](Right(PluginCollection.Facts(Map.empty, Map.empty))) {
      (before, target) =>
        for
          found <- before
          facts <- context.facts
            .get(target.target)
            .toRight(NonEmptyVector.one(PluginCollection.Problem.Missing(target.target)))
          span <- period(facts.period, plugin)
        yield target.target match
          case PictureTarget.Place(id) =>
            val place = facts
              .into[MediaPlace]
              .withFieldConst(_.id, MediaPlace.Id.lift.carried(id))
              .withFieldComputed(_.wikidata, _.qid.map(WikidataId.lift.carried(_)))
              .withFieldComputed(_.lat, _.point.map(point => Latitude.lift.carried(point.lat)))
              .withFieldComputed(_.lon, _.point.map(point => Longitude.lift.carried(point.lon)))
              .withFieldConst(_.period, span)
              .withFieldComputed(
                _.ids,
                _.ids.map(id => (GazetteerRef.Scheme.lift.carried(id.scheme), GazetteerRef.Id.lift.carried(id.id)))
              )
              .withFieldUnused(_.period)
              .transform
            PluginCollection.Facts(found.places.updated(target.target, place), found.events)
          case PictureTarget.Event(id) =>
            val event = facts
              .into[MediaEvent]
              .withFieldConst(_.id, MediaEvent.Id.lift.carried(id))
              .withFieldComputed(_.wikidata, _.qid.map(WikidataId.lift.carried(_)))
              .withFieldConst(_.period, span)
              .withFieldUnused(_.point)
              .withFieldUnused(_.period)
              .withFieldUnused(_.ids)
              .transform
            PluginCollection.Facts(found.places, found.events.updated(target.target, event))
          case PictureTarget.Source(_) => found
    }
