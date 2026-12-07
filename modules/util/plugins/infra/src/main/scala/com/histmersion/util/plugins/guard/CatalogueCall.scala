package com.histmersion.util.plugins.guard

import com.histmersion.domain.kernel.problem.Problems
import com.histmersion.plugin.api.{
  CatalogueEvent,
  CataloguePage,
  CatalogueQuery,
  EventCatalogue,
  Http,
  Licence,
  Plugin,
  Year
}
import com.histmersion.util.plugins.PluginGeneration.*
import com.histmersion.util.plugins.{ProviderCalled, Staged}

final class CatalogueCall private[guard] (catalogue: Staged.Contribution[EventCatalogue], call: PluginCall):
  def describe: Either[Problems, CatalogueCall.Description] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Describe))(
          Right(
            CatalogueCall.Description(
              value.title,
              value.licence,
              value.citation,
              value.home,
              value.requestIntervalMs,
              value.floorYear,
              value.everyPartEachImport
            )
          )
        )
    )

  def parts(query: CatalogueQuery): Either[Problems, Vector[EventCatalogue.ReadPart]] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Parts))(
          valueQuery(query).map(_ => value.parts(query))
        )
    )

  def read(part: EventCatalogue.ReadPart, query: CatalogueQuery, http: Http^): Either[Problems, CataloguePage] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Read))(
          valueQuery(query).flatMap(_ => value.read(part, query, http))
        )
    )

  def reread(stored: CatalogueEvent): Either[Problems, Option[CatalogueEvent]] =
    catalogue.lend([C^] =>
      (value: EventCatalogue^{C}) =>
        call.guarded(ProviderCalled.Operation.catalogue(ProviderCalled.Catalogue.Reread))(Right(value.reread(stored)))
    )

  private def valueQuery(query: CatalogueQuery): Either[Plugin.Failure, Unit] =
    if query.from.exists(_.plain > query.to.plain) then Left(Plugin.Failure.Invalid(Plugin.Failure.Field("from")))
    else Right(())

object CatalogueCall:
  final case class Description(
      title: EventCatalogue.Title,
      licence: Licence,
      citation: EventCatalogue.Citation,
      home: EventCatalogue.Home,
      requestIntervalMs: EventCatalogue.RequestIntervalMs,
      floorYear: Option[Year],
      everyPartEachImport: EventCatalogue.EveryPartEachImport
  ) derives CanEqual
