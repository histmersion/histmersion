package com.histmersion
package domain.research.articles

import util.database.SharedState
import util.identity.{Record, RecordService}

final class InMemoryWritingServiceSuite extends WritingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, WritingService.Site) => A): A =
    val articles = ArticleService.InMemory(SharedState(research))
    use(articles, site(articles))

  protected def writing(site: WritingService.Site): WritingService =
    WritingService.InMemory(site, RecordService.InMemory(SharedState(Record.Fates.none)))
