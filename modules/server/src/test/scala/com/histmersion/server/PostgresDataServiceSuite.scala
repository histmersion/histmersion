package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.data.{ReindexLocks, ReindexPort}
import domain.library.sources.{Body, PostgresSourceRepository, Put, Source, SourceService}
import util.data.registry.DataService
import util.database.{Instance, TestDatabase}
import util.identity.{OriginService, PostgresOriginRepository}

import hearth.kindlings.optics.syntax.*

final class PostgresDataServiceSuite extends DataServiceContract:
  import DataServiceContract.*

  protected def withWorld[A](use: World => A): A = TestDatabase.scratch("data_protocol") { settings =>
    TestDatabase.opened(settings, Instance.Holder("data-protocol")) { database =>
      val _ = database.migrate().getOrElse(fail("the migration chain did not apply"))
      val origin = OriginService(database.transactor, PostgresOriginRepository())
        .here()
        .fold(problems => fail(problems.toString), _.id)
      val sourceSite = site.modify(_.origin).setTo(origin)
      val sources = SourceService(
        database.transactor,
        PostgresSourceRepository(),
        sourceSite,
        Source.Referrer.Registry(Vector.empty)
      )
      val port = ReindexPort(
        PostgresSourceRepository(),
        ReindexLocks.postgres,
        sourceSite.modify(_.chunk).setTo(Body.Length(30))
      )
      val data = DataService(database.transactor, port)
      use(new World:
        def service: DataService[ReindexPort.Snapshot, ReindexPort.Change] = data

        def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
          sources.put(citekey = citekey, put = put, creator = creator)

        def rename(citekey: Citekey, to: Citekey, creator: Creator)(using
            Granted.LibraryWrite
        ): Either[Problems, Unit] =
          sources.rename(citekey = citekey, to = to, creator = creator).map(_ => ()))
    }
  }
