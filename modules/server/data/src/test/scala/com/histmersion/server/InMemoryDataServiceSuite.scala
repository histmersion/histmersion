package com.histmersion
package server

import domain.kernel.creator.Creator
import domain.kernel.grant.Granted
import domain.kernel.problem.Problems
import domain.library.{Citekey, LibraryState}
import domain.library.data.{LibraryProtocol, ReindexLocks, ReindexPort}
import domain.library.sources.{Body, PostgresSourceRepository, Put, Source, SourceService}
import util.data.registry.{DataService, OwnerPort, Registry}
import util.database.SharedState
import util.nonempty.NonEmptyVector

import hearth.kindlings.optics.syntax.*

import java.util.concurrent.atomic.AtomicReference

final class InMemoryDataServiceSuite extends DataServiceContract:
  import DataServiceContract.*

  protected def withWorld[A](use: World => A): A =
    val state = AtomicReference(DataService.DataState(LibraryState.empty))
    val sourceSite = site
    val port =
      ReindexPort(PostgresSourceRepository(), ReindexLocks.postgres, sourceSite.modify(_.chunk).setTo(Body.Length(30)))
    val registry = Registry
      .from(Vector(LibraryProtocol.contribution))
      .fold(conflict => fail(conflict.toString), identity)
    val registered = OwnerPort
      .registered(registry = registry, port = port)
      .fold(conflict => fail(conflict.toString), identity)
    val data = DataService.InMemory(state, registered)
    use(new World:
      def service: DataService[ReindexPort.Snapshot, ReindexPort.Change] = data
      def port: OwnerPort[ReindexPort.Snapshot, ReindexPort.Change, LibraryState] = registered.port

      private def changed[B](work: SourceService => Either[Problems, B]): Either[Problems, B] =
        val before = state.get()
        val local = SharedState(before.owners)
        work(SourceService.InMemory(local, sourceSite)).flatMap { result =>
          if state.compareAndSet(before, DataService.DataState(local.get())) then Right(result)
          else Left(NonEmptyVector.one(DataService.Refusal.ConcurrentWrite))
        }

      def put(citekey: Citekey, put: Put, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Source] =
        changed(_.put(citekey = citekey, put = put, creator = creator))

      def rename(citekey: Citekey, to: Citekey, creator: Creator)(using Granted.LibraryWrite): Either[Problems, Unit] =
        changed(_.rename(citekey = citekey, to = to, creator = creator)).map(_ => ()))
