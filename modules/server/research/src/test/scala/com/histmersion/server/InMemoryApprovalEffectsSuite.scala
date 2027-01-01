package com.histmersion
package server

import domain.automation.approvals.ApprovalService
import domain.library.LibraryState
import domain.library.citations.CitationService
import domain.library.sources.{Samples, SourceService}
import domain.research.articles.{ArticleService, ResearchState, WritingService}
import util.database.SharedMemory
import util.identity.{Record, RecordService}

final class InMemoryApprovalEffectsSuite extends ApprovalEffectsContract:
  protected def withWorld[A](use: ApprovalEffectsContract.World => A): A =
    val memory = SharedMemory()
    val library = memory.cell(LibraryState.empty)
    val sources = SourceService.InMemory(library, Samples.site)
    val articles = ArticleService.InMemory(memory.cell(ResearchState.empty))
    val writing = WritingService.InMemory(
      ApprovalEffectsContract.writingSite(
        articles,
        sources,
        CitationService.InMemory(library, ApprovalEffectsContract.citationSite(sources))
      ),
      RecordService.InMemory(memory.cell(Record.Fates.none))
    )
    use(
      ApprovalEffectsContract.World(
        ApprovalService.InMemory(memory, memory.cell(Vector.empty), ApprovalServiceContract.clock),
        sources,
        articles,
        writing,
        memory
      )
    )
