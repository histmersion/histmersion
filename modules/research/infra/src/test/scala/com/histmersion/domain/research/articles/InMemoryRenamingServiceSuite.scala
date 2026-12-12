package com.histmersion
package domain.research.articles

import util.identity.{Record, RecordService}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryRenamingServiceSuite extends RenamingServiceContract:
  protected def withServices[A](research: ResearchState)(use: RenamingServiceContract.Services => A): A =
    val articles = ArticleService.InMemory(AtomicReference(research))
    val records = RecordService.InMemory(AtomicReference(Record.Fates.none))
    use(
      RenamingServiceContract.Services(
        articles = articles,
        site = WritingServiceContract.over(articles),
        tombstoned = uids => records.fates(uids).map(_.tombstones.keySet),
        writing = site => WritingService.InMemory(site, records)
      )
    )
