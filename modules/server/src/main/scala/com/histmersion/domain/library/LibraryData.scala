package com.histmersion
package domain.library

import com.histmersion.domain.library.sources.SourcesData
import com.histmersion.util.data.{DataContribution, DataOwner, OwnedTable, TableName}
import com.histmersion.util.data.backup.{BackupShare, GuardedTable}
import com.histmersion.util.data.checks.CheckRule
import com.histmersion.util.data.diagnostics.DataFigures
import com.histmersion.util.data.exchange.{CarriedKind, MergeRules}
import com.histmersion.util.data.maintenance.MaintenanceTask
import com.histmersion.util.data.mirror.MirrorPlacement
import com.histmersion.util.storage.Location
import com.augustnagro.magnum.DbCon
import com.histmersion.util.data.mirror.Mirror
import com.histmersion.domain.library.sources.referrers.SourceReferrers
import com.histmersion.domain.Creator
import com.histmersion.domain.automation.workflows.InTreeWorkflow

final class LibraryData(referrers: SourceReferrers) extends DataContribution:
  val owner: DataOwner = LibraryData.owner

  val tables: List[OwnedTable] = OwnedTable.all(
    "sources",
    "source_aliases",
    "source_candidates",
    "source_chunks",
    "source_identifiers",
    "findings",
    "finding_places",
    "edges",
    "unresolved_edges",
    "assessments",
    "retraction_watch",
    "candidate_watches",
    "acquire_attempts",
    "upstream_quota"
  )

  override val stores: List[Location] = List(Location.IngestOriginals, Location.Spool, Location.CorpusFolder)

  override val backup: BackupShare =
    BackupShare(guarded = List(GuardedTable(TableName("sources"), GuardedTable.Noun("source"))))

  override val carried: List[CarriedKind] = LibraryExchange.carried(referrers)(using Creator.New.FromBundle)

  override val mergeRules: List[MergeRules] = LibraryExchange.mergeRules

  val SourceNotes: Mirror.Records = LibraryData.SourceNotes

  override val mirror: List[Mirror.Export] = List(new Mirror.Export:
    val owner: DataOwner = LibraryData.owner
    val records: Mirror.Records = LibraryData.SourceNotes
    val placement: MirrorPlacement = MirrorPlacement.SourceFiles)

  override val maintenance: List[MaintenanceTask] = List(SourcesData.reindex(owner))

  override val checks: List[CheckRule] = SourcesData.checks(owner)(using InTreeWorkflow.CheckFix.creator)

  def figures(using DbCon): DataFigures = DataFigures(SourcesData.figures)

object LibraryData:
  val owner: DataOwner = DataOwner("library")
  val SourceNotes: Mirror.Records = Mirror.Records("sources")
