package com.histmersion
package domain.media.imports

import com.histmersion.util.problem.Problem
import hearth.kindlings.optics.syntax.*

import com.histmersion.pluginhost.{HttpTransport, PluginMedia, Polite}

import com.histmersion.config.*
import com.histmersion.plugin.{MediaCollection, MediaMatchRule, MediaTarget}
import com.histmersion.util.ocr.ConverterClient
import com.histmersion.api.media.MediaImportReport
import com.histmersion.domain.Title
import com.histmersion.domain.catalogue.Place
import com.histmersion.domain.catalogue.Event
import io.github.iltotore.iron.constraint.any.Pure
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}

@tolerated(LintRule.Direction, "pending G12 (a domain names only lower places)")
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
trait MediaImporter:
  def check: MediaImporter.CheckName

  def title: Title

  def over: MediaImporter.OverText

  def batch: MediaConfig.ImportBatch

  def collection: MediaCollection
  def targets(
      place: Option[Place.Id],
      event: Option[Event.Id],
      limit: ImportService.TargetsLimit,
      refresh: ImportService.Refresh,
      since: Option[ImportService.Since]
  ): Either[Problem, List[Target]]
  def pending(since: Option[ImportService.Since]): ImportService.PendingCount

  def start()(using WritePermit)(using Creator.New): MediaImporter.Run

object MediaImporter:
  type CheckName = CheckName.T
  object CheckName extends Newtype[String, Pure]
  export CollectionImport.DryRun
  type ImporterName = ImporterName.T
  object ImporterName extends Newtype[String, Pure]
  type OverText = OverText.T
  object OverText extends Newtype[String, Pure]

  trait Run:
    def run(targets: List[Target], dryRun: DryRun, refresh: ImportService.Refresh): MediaImportReport
    def requests: Polite.RequestCount

  def over(asks: Set[MediaTarget]): OverText =
    if asks(MediaTarget.Places) && asks(MediaTarget.Events) then OverText("places and events")
    else if asks(MediaTarget.Events) then OverText("events")
    else OverText("places")

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  def of(
      name: ImporterName,
      col: MediaCollection,
      title: Title,
      imports: ImportService,
      store: MediaStore,
      cfg: () => MediaConfig,
      http: HttpTransport,
      converter: ConverterClient
  ): MediaImporter =
    val asks = PluginMedia.guard(Right(col.asks)).getOrElse(Set(MediaTarget.Places))
    val both = asks(MediaTarget.Places) && asks(MediaTarget.Events)
    val events = !asks(MediaTarget.Places)
    val pleiades = PluginMedia.guard(Right(col.placesCarrying)).toOption.flatten.isDefined
    val own = PluginMedia.guard(Right(col.matchRule)).toOption.contains(MediaMatchRule.Own)
    val checkName = BuiltinMedia.checkOf(BuiltinMedia.CheckOfName(name.value))
    val what = title
    new MediaImporter:
      val check = checkName
      val title = what
      @tolerated(LintRule.G47Self, "pending G47 (no FQN noise)")
      val over = MediaImporter.over(asks)
      def batch = cfg().importBatch
      def collection = col
      def targets(
          place: Option[Place.Id],
          event: Option[Event.Id],
          limit: ImportService.TargetsLimit,
          refresh: ImportService.Refresh,
          since: Option[ImportService.Since]
      ) =
        if both then imports.targets(ImportService.Provider(check.value), place, event, limit, refresh, since)
        else
          imports.collectionTargets(
            check,
            places = (if !events then ImportService.Places.WithPlaces else ImportService.Places.WithoutPlaces),
            place,
            event,
            ImportService.CollectionTargetsLimit(limit.value),
            refresh,
            since,
            pleiadesOnly =
              (if pleiades then ImportService.PleiadesOnly.PleiadesOnly else ImportService.PleiadesOnly.AnyGazetteer)
          )
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def pending(since: Option[ImportService.Since]) =
        if both then imports.pending(ImportService.Provider(check.value), since)
        else
          imports.collectionPending(
            check,
            places = (if !events then ImportService.Places.WithPlaces else ImportService.Places.WithoutPlaces),
            since,
            pleiadesOnly =
              (if pleiades then ImportService.PleiadesOnly.PleiadesOnly else ImportService.PleiadesOnly.AnyGazetteer)
          )
      @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
      def start()(using WritePermit)(using Creator.New) =
        val media = cfg()
        val fetch = new Polite(
          http,
          media
            .modify(_.requestIntervalMs)
            .setTo(
              PluginMedia
                .guard(Right(col.requestIntervalMs))
                .map(ms => MediaConfig.RequestIntervalMs(ms.value))
                .getOrElse(media.requestIntervalMs)
            ),
          refusalBackoffMs = PluginMedia
            .guard(Right(col.refusalBackoffMs))
            .map(_.map(ms => Polite.RefusalBackoffMs(ms.value)))
            .getOrElse(Nil)
        )
        val runs: (List[Target], DryRun, ImportService.Refresh) => MediaImportReport =
          if own then OwnImport(name, col, fetch, media).run(_, _, _, store)
          else
            val collection = CollectionImport(
              PluginCollection(
                BuiltinMedia.providerOf(BuiltinMedia.ProviderOfName(name.value)),
                col,
                BuiltinMedia.licencesFor(BuiltinMedia.LicencesForName(name.value), media)
              ),
              fetch,
              media,
              converter
            )
            (ts, dryRun, refresh) =>
              collection.run(
                ts,
                dryRun,
                refresh,
                store
              )
        new Run:
          def run(ts: List[Target], dryRun: DryRun, refresh: ImportService.Refresh) = runs(ts, dryRun, refresh)
          def requests = fetch.requests
