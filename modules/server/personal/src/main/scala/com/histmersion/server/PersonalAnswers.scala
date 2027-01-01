package com.histmersion
package server

import api.kernel.problem.{Problem as WireProblem}
import domain.kernel.problem.Problem
import domain.personal.{Bookmark, Note, Personal, ReadMark, Seen, Target}
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class PersonalAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case owner: Personal.Problem             => PersonalAnswers.owner(owner)
    case target: Target.Problem              => PersonalAnswers.target(target)
    case missing: Bookmark.Problem           => PersonalAnswers.bookmark(missing)
    case note: Note.Problem                  => PersonalAnswers.note(note)
    case mark: ReadMark.Problem              => PersonalAnswers.reading(mark)
    case board: Seen.Problem                 => PersonalAnswers.seen(board)
    case _ => lower.wire(problem)

object PersonalAnswers:
  def apply(): PersonalAnswers = new PersonalAnswers(UtilAnswers())

  import UtilAnswers.entry

  private def owner(problem: Personal.Problem): WireProblem = problem match
    case Personal.Problem.Anonymous =>
      entry(
        WireProblem.Group("personal"),
        WireProblem.Case("Anonymous"),
        WireProblem.Text("bookmarks, notes and read marks are a person's: an anonymous request has none")
      )
    case Personal.Problem.Automated =>
      entry(
        WireProblem.Group("personal"),
        WireProblem.Case("Automated"),
        WireProblem.Text("bookmarks, notes and read marks are a person's: the server's own work has none")
      )

  private def target(problem: Target.Problem): WireProblem =
    val group = WireProblem.Group("target")
    problem match
      case Target.Problem.MissingKey =>
        entry(group, WireProblem.Case("MissingKey"), WireProblem.Text("an item is marked by its key: id is missing"))
      case Target.Problem.MissingPoint =>
        entry(
          group,
          WireProblem.Case("MissingPoint"),
          WireProblem.Text("a place on the map needs both lat and lon")
        )
      case Target.Problem.MissingPeriod =>
        entry(group, WireProblem.Case("MissingPeriod"), WireProblem.Text("a period needs both from and to"))
      case Target.Problem.EmptyView =>
        entry(
          group,
          WireProblem.Case("EmptyView"),
          WireProblem.Text("a map view needs its state, a place or a period")
        )
      case Target.Problem.NotAnItem =>
        entry(
          group,
          WireProblem.Case("NotAnItem"),
          WireProblem.Text("only an item (a source, an article, …) is read; a view, a point or a period is not")
        )
      case Target.Problem.OutOfRange(_) =>
        entry(group, WireProblem.Case("OutOfRange"), WireProblem.Text("a value of the target is out of its range"))

  private def bookmark(problem: Bookmark.Problem): WireProblem = problem match
    case Bookmark.Problem.Missing(_) =>
      entry(WireProblem.Group("bookmark"), WireProblem.Case("Missing"), WireProblem.Text("no bookmark has this id"))

  private def note(problem: Note.Problem): WireProblem =
    val group = WireProblem.Group("note")
    problem match
      case Note.Problem.Missing(_) =>
        entry(group, WireProblem.Case("Missing"), WireProblem.Text("no note has this id"))
      case Note.Problem.Changed(_, _) =>
        entry(
          group,
          WireProblem.Case("Changed"),
          WireProblem.Text("the note changed since it was read; read it again")
        )
      case Note.Problem.Unattached(_) =>
        entry(
          group,
          WireProblem.Case("Unattached"),
          WireProblem.Text("a note is written on an item or a place on the map, never on a view or a period")
        )
      case Note.Problem.Blank =>
        entry(group, WireProblem.Case("Blank"), WireProblem.Text("a note needs some text"))
      case Note.Problem.TooLong(_) =>
        entry(
          group,
          WireProblem.Case("TooLong"),
          WireProblem.Text("the note is longer than the setting histmersion.personal.note-length allows")
        )

  private def reading(problem: ReadMark.Problem): WireProblem = problem match
    case ReadMark.Problem.Unreadable(_) =>
      entry(
        WireProblem.Group("reading"),
        WireProblem.Case("Unreadable"),
        WireProblem.Text("only sources and articles are marked read")
      )

  private def seen(problem: Seen.Problem): WireProblem = problem match
    case Seen.Problem.UnknownBoard(asked) =>
      entry(
        WireProblem.Group("seen"),
        WireProblem.Case("UnknownBoard"),
        UtilAnswers.text(
          s"unknown board '${asked.shown}' — one of: ${Seen.Window.values.map(_.board.shown).mkString(", ")}"
        )
      )
