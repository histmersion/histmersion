package com.histmersion
package server

import domain.library.LibraryState
import domain.library.sources.{Samples, Source, SourceService}
import domain.media.assets.{AssetService, DisplayService, TargetFacts}
import domain.media.covers.CoverCandidates
import domain.media.imports.ImportService
import util.database.SharedMemory
import util.identity.Ids

import java.util.Random

final class InMemoryCoverCandidatesSuite extends CoverCandidatesContract:
  protected def fixture[A](use: CoverCandidatesContract.World => A): A =
    val transactions = SharedMemory()
    val state = transactions.cell(CoverCandidatesContract.library)
    val memory = Source.Media()
    val site = AssetService.Site(TestLibraryDefaults.clock, Ids(TestLibraryDefaults.clock, Random(19)), Samples.origin)
    use(
      CoverCandidatesContract.World(
        candidates = CoverCandidates.InMemory(state, memory),
        sources = SourceService.InMemory(state, Samples.site),
        assets = AssetService.InMemory(state, memory, site),
        displays = DisplayService.InMemory(state, memory, TargetFacts.Known[LibraryState](Map.empty)),
        imports = ImportService.InMemory(state, memory, TestLibraryDefaults.clock),
        transactions = transactions
      )
    )
