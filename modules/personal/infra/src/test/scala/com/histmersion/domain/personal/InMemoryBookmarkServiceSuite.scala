package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import java.util.concurrent.atomic.AtomicReference

final class InMemoryBookmarkServiceSuite extends BookmarkServiceContract:
  protected def withService[A](site: BookmarkService.Site)(use: BookmarkService => A): A =
    use(BookmarkService.InMemory(state = AtomicReference(Map.empty[Id[Bookmark], Bookmark]), site = site))
