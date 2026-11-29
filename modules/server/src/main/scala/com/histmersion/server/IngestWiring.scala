package com.histmersion
package server

import com.histmersion.domain.library.ingest.{IngestControllers, IngestQueue, QueuedIngest, SeedImport, Upload}
import com.histmersion.domain.library.sources.SourceService
import com.histmersion.domain.media.assets.AssetService
import com.histmersion.util.jobs.JobRecords
import com.histmersion.util.ocr.ConverterClient
import com.histmersion.domain.library.acquisition.Spool
import com.histmersion.util.storage.{Location, Store}
import com.histmersion.domain.library.Citekey
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{movesTo, FeaturePlace}

@movesTo(FeaturePlace.Server)
final class IngestWiring(
    deps: Deps,
    converter: ConverterClient,
    sources: SourceService,
    figures: AssetService,
    afterStore: Citekey => (WritePermit, Creator.New) ?=> Option[IngestQueue.Note]
):
  private def originals: Store = deps.storage.store(Location.IngestOriginals)

  def spool: Spool = Spool(deps.storage.store(Location.Spool))

  val queue: IngestQueue = new IngestQueue(
    sources,
    figures,
    deps.queues,
    JobRecords(() => deps.ds),
    () => originals,
    converter,
    () => deps.cfg,
    deps.maintenance,
    deps.clock,
    () => deps.ds,
    deps.pins,
    afterStore
  )

  val controllers: IngestControllers =
    IngestControllers(
      sources,
      deps.queues,
      queue,
      () => originals,
      ServerToolFiles(() => deps.cfg),
      () => deps.cfg,
      deps.maintenance
    )

  val jobs: QueuedIngest = QueuedIngest(controllers, sources, c => spool.get(c.key).map(Upload.stored))

  val seed: SeedImport = SeedImport(sources, (ck, fs) => figures.addFigures(ck, fs))
