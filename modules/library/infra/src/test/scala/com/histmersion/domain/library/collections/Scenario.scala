package com.histmersion
package domain.library.collections

import domain.kernel.creator.Creator
import domain.kernel.entity.Id
import domain.kernel.grant.Granted
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.ingest.{Ingest, Originals, StoredOriginals, Upload}
import domain.library.sources.{Body, Samples, Source, SourceService}
import domain.library.stored.StoredIngest
import util.identity.Ids
import util.jobs.{Job, JobService}
import util.nonempty.NonEmptyVector
import util.storage.{Files, Location}

import java.util.Random
import java.util.concurrent.atomic.AtomicReference

import scala.caps.SharedCapability

final class Scenario(val sources: SourceService) extends SharedCapability:
  val provider: Shelf = Shelf()
  val originals: Originals =
    StoredOriginals(originals = Files.inMemory(Location.IngestOriginals), acquired = Files.inMemory(Location.Spool))
  val jobs: JobService = JobService.InMemory(
    AtomicReference(Map.empty[Id[Job], Job]),
    Samples.site.clock,
    Ids(Samples.site.clock, Random(5))
  )
  private val items = new Ingest.Queue.Items:
    def check(item: Ingest.Item): Either[Problems, Unit] = Left(NonEmptyVector.one(Ingest.Problem.MissingItem(item)))
  val queue: Ingest.Queue = Ingest.Queue(sources, originals, jobs, items, Upload.Size(1048576L), StoredIngest)
  val collections: Collections = Collections(sources, provider, originals, queue)

  def save(citekey: Citekey): Either[Problems, Source] =
    given Granted.LibraryWrite = Granted.LibraryWrite(Principal.Local)
    val upload = Shelf.copy.upload
    for
      sha <- originals.digest(upload)
      _ <- originals.store(upload, sha)
      source <- sources.converted(citekey, Body.Text("A converted body"), sha, Creator.Manual(Creator.Part.Unrecorded))
    yield source
