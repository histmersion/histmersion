package com.histmersion.domain.personal

import com.histmersion.util.database.{Database, Instance, TestDatabase}

final class PostgresNoteServiceSuite extends NoteServiceContract:
  private def application: Instance.Holder = Instance.Holder("note-service-suite")

  protected def withService[A](site: NoteService.Site)(use: NoteService => A): A =
    TestDatabase.scratch("notes") { settings =>
      Database.open(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(NoteService(transactor = database.transactor, repository = PostgresNoteRepository(), site = site))
      }
    }
