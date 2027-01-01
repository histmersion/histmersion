package com.histmersion
package server

import domain.kernel.entity.Id
import domain.kernel.problem.Problems
import domain.personal.{
  Bookmark,
  BookmarkService,
  Note,
  NoteService,
  Personal,
  ReadingService,
  ReadMark,
  Seen,
  SeenService,
  Target
}
import util.database.SharedState
import util.identity.{Ids, Record, RecordService, Reference}
import util.runtime.Live

import java.util.Random

object TestPersonalComposition:
  def apply(
      util: UtilComposition,
      targets: Vector[PersonalOwners.Targets],
      tallies: Seen.Tallies = quiet
  ): PersonalComposition =
    val owners = PersonalOwners
      .of(targets, RecordService.InMemory(SharedState(Record.Fates.none)))
      .fold(problems => throw AssertionError(problems.toString), identity)
    PersonalComposition(
      bookmarks = BookmarkService.InMemory(
        SharedState(Map.empty[Id[Bookmark], Bookmark]),
        BookmarkService.Site(
          TestDefaults.clock,
          Ids(TestDefaults.clock, Random(17)),
          TestDefaults.origin,
          owners.referables
        )
      ),
      notes = NoteService.InMemory(
        SharedState(Map.empty[Id[Note], Note]),
        NoteService.Site(
          clock = TestDefaults.clock,
          ids = Ids(TestDefaults.clock, Random(23)),
          origin = TestDefaults.origin,
          referables = owners.referables
        )
      ),
      reading = ReadingService.InMemory(
        SharedState(Map.empty[(Personal.Owner, Reference.Kind, Target.Key), ReadMark]),
        ReadingService.Site(
          clock = TestDefaults.clock,
          ids = Ids(TestDefaults.clock, Random(29)),
          origin = TestDefaults.origin,
          referables = owners.referables,
          readables = owners.readables
        )
      ),
      seen = SeenService.InMemory(
        state = SharedState(Map.empty[Seen.Board, Personal.Time]),
        clock = TestDefaults.clock
      ),
      noteLength = Live.fixed(Note.Length(50000)),
      tallies = tallies,
      listLimit = util.listLimit,
      authorizer = util.authorizer
    )

  def quiet: Seen.Tallies = new Seen.Tallies:
    def tally(window: Seen.Window): Either[Problems, Seen.Tally] = Right(Seen.Tally(Seen.Count(0), None))
