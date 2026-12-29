package com.histmersion
package cli

import api.automation.activity.ActivityOperations
import api.automation.agents.RunOperations
import api.basemap.BasemapOperations
import api.catalogue.periods.PeriodsOperations
import api.catalogue.places.PlacesOperations
import api.data.backup.BackupOperations
import api.data.checks.LintOperations
import api.data.credits.CreditOperations
import api.data.diagnostics.AboutOperations
import api.data.exchange.{BundleOperations, MergeOperations}
import api.data.maintenance.MaintenanceOperations
import api.data.storage.StorageOperations
import api.kernel.Markdown
import api.kernel.operation.{Answer, Asked, Catalogue, Command, Rendered}
import api.library.LibraryOperations
import api.library.acquisition.AcquireOperations
import api.library.acquisition.AcquisitionOperations
import api.library.acquisition.DiscoveryOperations
import api.library.collections.CollectionsOperations
import api.library.query.QueryOperations
import api.library.search.SearchOperations
import api.media.assets.AssetOperations
import api.media.covers.CoverOperations
import api.media.figures.FigureOperations
import api.media.imports.ImportOperations
import api.media.links.AssetLinkOperations
import api.media.pictures.PictureOperations
import api.personal.PersonalOperations
import api.plugins.PluginsOperations
import api.research.articles.ArticleOperations
import api.settings.SettingsOperations
import api.settings.instance.InstanceOperations
import cli.kernel.{Invocation, Shell}

final class CatalogueRendering private (entries: Vector[CatalogueRendering.Entry]) extends Shell.Rendering:
  def markdown(invocation: Invocation, status: Int, body: String): Option[Markdown] =
    entries.find(_.words == invocation.command.words).flatMap(_.rendered(invocation.asked, status, body))

object CatalogueRendering:
  final private class Entry(val words: Vector[Command.Word], render: (Asked, Int, String) -> Option[Markdown]):
    def rendered(asked: Asked, status: Int, body: String): Option[Markdown] = render(asked, status, body)

  private def entry[Op[_, _], I, O](catalogue: Catalogue[Op] & Rendered[Op], declared: Op[I, O]): Entry =
    val operation = catalogue.operation(declared)
    Entry(
      catalogue.words(declared),
      (asked, status, body) =>
        Answer.of(operation, status, body) match
          case Answer.Answered(value) =>
            asked
              .input(operation)
              .map(input => catalogue.markdown(declared, input, value))
              .orElse(catalogue.received(declared, value))
          case Answer.Refused(_) => None
          case Answer.Garbled    => None
    )

  private def of[Op[_, _]](catalogue: Catalogue[Op] & Rendered[Op]): Vector[Entry] =
    catalogue.operations.map(declared => entry(catalogue, declared.declared))

  def every: CatalogueRendering =
    CatalogueRendering(
      of(RunOperations) ++ of(ActivityOperations) ++ of(InstanceOperations) ++ of(AboutOperations) ++ of(
        PluginsOperations
      ) ++ of(
        SettingsOperations
      ) ++ of(
        PersonalOperations
      ) ++ of(
        PeriodsOperations
      ) ++ of(
        PlacesOperations
      ) ++ of(CreditOperations) ++ of(BackupOperations) ++ of(BundleOperations) ++ of(MergeOperations) ++ of(
        MaintenanceOperations
      ) ++ of(
        StorageOperations
      ) ++ of(LintOperations) ++ of(
        LibraryOperations
      ) ++ of(
        SearchOperations
      ) ++ of(
        QueryOperations
      ) ++ of(
        AcquisitionOperations
      ) ++ of(DiscoveryOperations) ++ of(ArticleOperations) ++ of(AcquireOperations) ++ of(CollectionsOperations) ++ of(
        BasemapOperations
      ) ++ of(PictureOperations) ++ of(AssetOperations) ++ of(AssetLinkOperations) ++ of(FigureOperations) ++ of(
        ImportOperations
      ) ++ of(
        CoverOperations
      )
    )
