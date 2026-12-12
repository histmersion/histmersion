package com.histmersion
package domain.research.articles

import domain.research.articles.review.LedgerService
import util.identity.{Record, RecordService}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryRenamingServiceSuite extends RenamingServiceContract:
  protected def withServices[A](research: ResearchState)(use: RenamingServiceContract.Services => A): A =
    val state = AtomicReference(research)
    val articles = ArticleService.InMemory(state)
    val records = RecordService.InMemory(AtomicReference(Record.Fates.none))
    use(
      RenamingServiceContract.Services(
        articles = articles,
        site = WritingServiceContract.over(articles),
        tombstoned = uids => records.fates(uids).map(_.tombstones.keySet),
        writing = site => WritingService.InMemory(site, records),
        ledgers = LedgerService.InMemory(state)
      )
    )
