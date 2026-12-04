package com.histmersion.domain.personal

import com.histmersion.domain.kernel.entity.Id
import java.util.concurrent.atomic.AtomicReference

final class InMemoryNoteServiceSuite extends NoteServiceContract:
  protected def withService[A](site: NoteService.Site)(use: NoteService => A): A =
    use(NoteService.InMemory(state = AtomicReference(Map.empty[Id[Note], Note]), site = site))
