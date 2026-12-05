package com.histmersion.server

import com.histmersion.api.settings.instance.Info
import com.histmersion.config.settings.{LayeredSettings, Layers, ReferenceConf}
import com.histmersion.domain.kernel.entity.Id
import com.histmersion.domain.kernel.paging.Paging
import com.histmersion.domain.personal.{Bookmark, BookmarkService, Note, NoteService, Referables}
import com.histmersion.util.database.Schema
import com.histmersion.util.identity.{Ids, Origin}
import com.histmersion.util.runtime.{Graph, Live}
import com.histmersion.util.settings.{Access, Reload, SettingsFile}
import java.time.{Clock, Instant, ZoneOffset}
import java.util.Random
import java.util.concurrent.atomic.AtomicReference

final case class TestComposition(reference: String, trusted: Vector[Access.Network]):
  def composition: Composition =
    val layers = Layers
      .of(reference, Layers.UserFile.none, Map.empty)
      .fold(problem => throw AssertionError(problem.toString), identity)
    val file = SettingsFile.InMemory(AtomicReference(None))
    Composition(
      settings = LayeredSettings(layers, ReferenceConf.of(reference).catalogue, file),
      access = Access(
        trusted = trusted,
        authenticated = Vector.empty,
        refused = Vector.empty,
        hosts = Vector.empty,
        origins = Vector.empty,
        key = None
      ),
      info = Info(Info.Name("Histmersion"), Info.Version("test")),
      schema = Schema.Version("116"),
      bookmarks = BookmarkService.InMemory(AtomicReference(Map.empty[Id[Bookmark], Bookmark]), TestComposition.site),
      notes = NoteService.InMemory(
        AtomicReference(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestComposition.clock,
          ids = Ids(TestComposition.clock, Random(23)),
          origin = TestComposition.origin,
          referables = Referables.none
        )
      ),
      listLimit = Live.fixed(Paging.Size(200)),
      reloading = Reloading(Graph(layers, TestComposition.clock), file, Reload.Drain(0L))
    )

object TestComposition:
  def clock: Clock = Clock.fixed(Instant.parse("2026-12-05T10:15:30Z"), ZoneOffset.UTC)

  def origin: Id[Origin] = Id.v7[Origin](Instant.parse("2026-12-05T10:00:00Z"), Id.Random(high = 1L, low = 2L))

  def site: BookmarkService.Site =
    BookmarkService.Site(clock = clock, ids = Ids(clock, Random(17)), origin = origin, referables = Referables.none)
