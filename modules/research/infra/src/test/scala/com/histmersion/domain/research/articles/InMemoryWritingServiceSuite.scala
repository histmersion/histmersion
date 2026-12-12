package com.histmersion
package domain.research.articles

import util.identity.{Record, RecordService}

import java.util.concurrent.atomic.AtomicReference

final class InMemoryWritingServiceSuite extends WritingServiceContract:
  protected def withServices[A](research: ResearchState)(use: (ArticleService, WritingService.Site) => A): A =
    val articles = ArticleService.InMemory(AtomicReference(research))
    use(articles, site(articles))

  protected def writing(site: WritingService.Site): WritingService =
    WritingService.InMemory(site, RecordService.InMemory(AtomicReference(Record.Fates.none)))
