package com.histmersion
package domain.personal

import domain.kernel.entity.Id
import util.database.SharedState

final class InMemoryNoteServiceSuite extends NoteServiceContract:
  protected def withService[A](site: NoteService.Site)(use: NoteService => A): A =
    use(NoteService.InMemory(state = SharedState(Map.empty[Id[Note], Note]), initial = site))
