package com.histmersion
package domain.personal

import domain.kernel.entity.Id
import util.database.SharedState

final class InMemoryBookmarkServiceSuite extends BookmarkServiceContract:
  protected def withService[A](site: BookmarkService.Site)(use: BookmarkService => A): A =
    use(BookmarkService.InMemory(state = SharedState(Map.empty[Id[Bookmark], Bookmark]), initial = site))
