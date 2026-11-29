package com.histmersion
package api

import com.histmersion.api.automation.AgentJobKinds
import com.histmersion.api.catalogue.EventsJobKinds
import com.histmersion.api.catalogue.EvidenceJobKinds
import com.histmersion.api.catalogue.PlacesJobKinds
import com.histmersion.api.library.AcquisitionJobKinds
import com.histmersion.api.library.IngestJobKinds
import com.histmersion.api.media.CoversJobKinds
import com.histmersion.api.media.ImportJobKinds
import com.histmersion.api.basemap.BasemapJobKinds
import com.histmersion.api.exchange.ExchangeJobKinds
import com.histmersion.api.maintenance.MaintenanceJobKinds
import com.histmersion.api.jobs.JobKinds
import com.histmersion.api.catalogue.{EventImportReport, EventRederiveReport, SkippedPeriod}
import com.histmersion.api.exchange.InitPlan
import com.histmersion.api.jobs.JobDetail
import com.histmersion.api.maintenance.VacuumPlan
import com.histmersion.api.library.Acquire
import com.histmersion.lint.{movesTo, FeaturePlace}
import com.histmersion.lint.{tolerated, LintRule}

@movesTo(FeaturePlace.Api)
object RegisteredJobKinds:
  val all: JobKinds = JobKinds(
    List(
      IngestJobKinds.Ingest,
      IngestJobKinds.Reocr,
      ExchangeJobKinds.Init,
      ExchangeJobKinds.MergeApply,
      MaintenanceJobKinds.Vacuum,
      AgentJobKinds.Agent,
      AcquisitionJobKinds.AcquireRecheck,
      BasemapJobKinds.BasemapFetch,
      PlacesJobKinds.PlacesFetch,
      PlacesJobKinds.PlacesHierarchy,
      EventsJobKinds.EventsImport,
      EvidenceJobKinds.EventsCandidates,
      EventsJobKinds.EventsRederive,
      PlacesJobKinds.SiteTypes,
      ImportJobKinds.MediaImport,
      CoversJobKinds.MediaCovers
    ),
    List(
      InitPlan.Detail,
      SkippedPeriod.Skipped,
      SkippedPeriod.SkippedCount,
      ExchangeJobKinds.PlanHash,
      VacuumPlan.Detail,
      ImportJobKinds.Media,
      EventsJobKinds.Catalogue,
      EventImportReport.Detail,
      EventRederiveReport.Detail,
      JobDetail.Purpose,
      Acquire.Checks.RecheckJob.Detail
    )
  )
