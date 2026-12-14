package com.histmersion
package domain.research.articles

import domain.research.articles.review.LedgerService
import util.database.SharedState
import util.identity.{Record, RecordService}

final class InMemoryRenamingServiceSuite extends RenamingServiceContract:
  protected def withServices[A](research: ResearchState)(use: RenamingServiceContract.Services => A): A =
    val state = SharedState(research)
    val articles = ArticleService.InMemory(state)
    val records = RecordService.InMemory(SharedState(Record.Fates.none))
    use(
      RenamingServiceContract.Services(
        articles = articles,
        site = WritingServiceContract.over(articles),
        tombstoned = uids => records.fates(uids).map(_.tombstones.keySet),
        writing = site => WritingService.InMemory(site, records),
        ledgers = LedgerService.InMemory(state)
      )
    )
