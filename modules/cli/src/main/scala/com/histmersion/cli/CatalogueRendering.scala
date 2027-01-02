package com.histmersion
package cli

import api.automation.activity.ActivityOperations
import api.automation.agents.{AgentOperations, AgentStateOperations, RunOperations}
import api.automation.approvals.ApprovalOperations
import api.automation.autopilot.AutopilotOperations
import api.automation.goals.GoalOperations
import api.automation.managers.ManagerOperations
import api.automation.models.ModelOperations
import api.automation.floor.FloorOperations
import api.automation.scheduler.SchedulerOperations
import api.automation.worklists.QueueOperations
import api.basemap.BasemapOperations
import api.catalogue.events.{EventCataloguesOperations, EventsOperations}
import api.catalogue.evidence.EvidenceOperations
import api.catalogue.gazetteer.GazetteerOperations
import api.catalogue.maptiles.MapTilesOperations
import api.catalogue.periods.PeriodsOperations
import api.catalogue.places.PlacesOperations
import api.data.backup.BackupOperations
import api.data.checks.LintOperations
import api.data.credits.CreditOperations
import api.data.diagnostics.AboutOperations
import api.data.exchange.{BundleOperations, MergeOperations}
import api.data.maintenance.MaintenanceOperations
import api.data.mirror.MirrorOperations
import api.data.storage.StorageOperations
import api.jobs.JobsOperations
import api.kernel.Markdown
import api.kernel.operation.{Answer, Asked, Catalogue, Command, Rendered}
import api.library.LibraryOperations
import api.library.acquisition.{
  AcquireOperations,
  AcquisitionOperations,
  BacklogOperations,
  DiscoveryOperations,
  RecheckOperations,
  SweepOperations
}
import api.library.collections.CollectionsOperations
import api.library.ingest.IngestOperations
import api.library.notes.SeedOperations
import api.library.query.QueryOperations
import api.library.search.SearchOperations
import api.log.LogOperations
import api.media.assets.{AssetOperations, IiifOperations}
import api.media.covers.CoverOperations
import api.media.figures.FigureOperations
import api.media.imports.ImportOperations
import api.media.links.AssetLinkOperations
import api.media.pictures.PictureOperations
import api.personal.PersonalOperations
import api.plugins.PluginsOperations
import api.research.articles.ArticleOperations
import api.research.resolve.ResolveOperations
import api.settings.SettingsOperations
import api.settings.instance.InstanceOperations
import cli.kernel.{Invocation, Shell}

final class CatalogueRendering private (entries: Vector[CatalogueRendering.Entry]) extends Shell.Rendering:
  def markdown(invocation: Invocation, status: Int, body: String): Option[Markdown] =
    entries.find(_.words == invocation.command.words).flatMap(_.rendered(invocation.asked, status, body))

  def renders(command: Command): Boolean = entries.exists(_.words == command.words)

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
      Vector(
        of(RunOperations),
        of(ActivityOperations),
        of(AgentOperations),
        of(AgentStateOperations),
        of(ApprovalOperations),
        of(AutopilotOperations),
        of(GoalOperations),
        of(ManagerOperations),
        of(ModelOperations),
        of(SchedulerOperations),
        of(FloorOperations),
        of(QueueOperations),
        of(InstanceOperations),
        of(AboutOperations),
        of(PluginsOperations),
        of(SettingsOperations),
        of(PersonalOperations),
        of(PeriodsOperations),
        of(PlacesOperations),
        of(EventsOperations),
        of(EventCataloguesOperations),
        of(EvidenceOperations),
        of(GazetteerOperations),
        of(MapTilesOperations),
        of(CreditOperations),
        of(BackupOperations),
        of(BundleOperations),
        of(MergeOperations),
        of(MaintenanceOperations),
        of(MirrorOperations),
        of(StorageOperations),
        of(JobsOperations),
        of(LogOperations),
        of(LintOperations),
        of(LibraryOperations),
        of(SearchOperations),
        of(QueryOperations),
        of(AcquisitionOperations),
        of(DiscoveryOperations),
        of(BacklogOperations),
        of(RecheckOperations),
        of(SweepOperations),
        of(IngestOperations),
        of(SeedOperations),
        of(ArticleOperations),
        of(ResolveOperations),
        of(AcquireOperations),
        of(CollectionsOperations),
        of(BasemapOperations),
        of(PictureOperations),
        of(AssetOperations),
        of(IiifOperations),
        of(AssetLinkOperations),
        of(FigureOperations),
        of(ImportOperations),
        of(CoverOperations)
      ).flatten
    )
