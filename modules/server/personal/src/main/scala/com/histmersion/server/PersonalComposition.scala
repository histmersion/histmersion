package com.histmersion
package server

import config.personal.PersonalConfig
import config.settings.Layers
import domain.kernel.paging.Paging
import domain.kernel.problem.Problems
import domain.personal.{
  BookmarkService,
  MarksControllers,
  MarksHandlers,
  Note,
  NoteService,
  ReadingService,
  Seen,
  SeenService
}
import operations.grant.Authorizer
import util.http.Http
import util.nonempty.NonEmptyVector
import util.runtime.{Graph, Hot, Live, Plan}
import util.settings.Setting

import scala.caps.SharedCapability

final class PersonalComposition(
    val bookmarks: BookmarkService,
    val notes: NoteService,
    val reading: ReadingService,
    val seen: SeenService,
    val noteLength: Live[Note.Length],
    tallies: Seen.Tallies,
    listLimit: Live[Paging.Size],
    authorizer: Authorizer
) extends SharedCapability:
  lazy val marksControllers: MarksControllers =
    MarksControllers(bookmarks, notes, reading, seen, tallies, listLimit, noteLength)
  lazy val marksHandlers: MarksHandlers = MarksHandlers(marksControllers, authorizer)

object PersonalComposition:
  def listLimit(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Paging.Size]] =
    personal(graph, Plan.Name("personal.list-limit"), Setting.Key("histmersion.personal.list-limit"))(_.listLimit)

  def noteLength(graph: Graph[Layers, Http^{}])(using outbound: Http^): Either[Problems, Live[Note.Length]] =
    personal(graph, Plan.Name("personal.note-length"), Setting.Key("histmersion.personal.note-length"))(_.noteLength)

  private def personal[A](graph: Graph[Layers, Http^{}], name: Plan.Name, key: Setting.Key)(
      picked: PersonalConfig -> A
  )(using outbound: Http^): Either[Problems, Live[A]] =
    graph
      .node[A](name, Vector.empty, Vector(Plan.Key.lift.carried(key)))(building =>
        PersonalConfig
          .settings(building.config.resolved)
          .map(picked)
          .left
          .map(_ => NonEmptyVector.one(Setting.Problem.Malformed(key)))
      )(using Hot.Release.nothing, outbound)
      .map(hot => Live.of(graph, hot))
