package com.histmersion.domain.personal

import com.histmersion.util.database.{Database, Instance, TestDatabase}

final class PostgresBookmarkServiceSuite extends BookmarkServiceContract:
  private def application: Instance.Holder = Instance.Holder("bookmark-service-suite")

  protected def withService[A](site: BookmarkService.Site)(use: BookmarkService => A): A =
    TestDatabase.scratch("bookmarks") { settings =>
      Database.open(settings, application) { database =>
        val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
        use(BookmarkService(transactor = database.transactor, repository = PostgresBookmarkRepository(), site = site))
      }
    }
