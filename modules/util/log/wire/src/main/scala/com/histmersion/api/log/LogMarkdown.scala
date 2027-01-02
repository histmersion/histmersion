package com.histmersion
package api.log

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

object LogMarkdown:
  def page(found: LogPage): Markdown =
    val origin = found.origin match
      case LogPage.Origin.Database => Vector.empty
      case LogPage.Origin.File     => Vector("_Read from the log file: the database could not answer._", "")
    val lines = if found.events.isEmpty then Vector("_No events._") else found.events.map(line)
    val older = found.next.toVector.flatMap(cursor =>
      Vector("", s"_Older: ask again with the same filters and before `${cursor.shown}`._")
    )
    Markdown.lines(origin ++ lines ++ older)

  private def line(event: LogEvent): String =
    val named = if event.subjects.isEmpty then "" else event.subjects.map(ref).mkString(" (", ", ", ")")
    val label = event.label.fold("")(marked => s" [${marked.shown}]")
    s"- ${shownAt(event.at)} · ${what(event.what)}$named · trace `${event.trace.shown}`$label"

  private def ref(subject: LogEvent.Subject): String = subject match
    case LogEvent.Subject.Source(key)   => s"source:${key.shown}"
    case LogEvent.Subject.Job(key)      => s"job:${key.shown}"
    case LogEvent.Subject.AgentRun(key) => s"run:${key.shown}"
    case LogEvent.Subject.Problem(key)  => s"problem:${key.shown}"
    case LogEvent.Subject.Request(key)  => s"request:${key.shown}"

  private def what(happened: LogEvent.What): String = happened match
    case LogEvent.What.RequestAnswered(operation, method, status, ms, client, search) =>
      val from = client.fold("")(address => s" from ${address.shown}")
      val searching = search.fold("")(text => s" searching “${text.shown}”")
      s"${method.shown} ${operation.shown} → ${status.shown} in ${ms.shown} ms$from$searching"
    case LogEvent.What.RequestAbandoned(operation, method, ms) =>
      s"${method.shown} ${operation.shown}: the client went away after ${ms.shown} ms, before the whole answer was sent"
    case LogEvent.What.RequestsCounted(operation, count, failed) =>
      s"${operation.shown}: ${count.shown} request(s), ${failed.shown} failed"
    case LogEvent.What.ProviderCalled(upstream, host, status, ms) =>
      s"${upstream.shown} (${host.shown}) → ${status.fold("unreachable")(_.shown)} in ${ms.shown} ms"
    case LogEvent.What.Written(table, change, rows, keys) =>
      val counted = rows.fold("")(count => s" ${count.shown} row(s)")
      val named = if keys.isEmpty then "" else keys.map(_.shown).mkString(": ", ", ", "")
      s"${word(change)} ${table.shown}$counted$named"
    case LogEvent.What.ProblemRaised(id, problem) =>
      s"problem ${problem.shown}${id.fold("")(found => s" (id `${found.shown}`)")}"
    case LogEvent.What.Lost(count, LogEvent.Loss.QueueFull) =>
      s"${count.shown} event(s) lost: the log's queue was full"
    case LogEvent.What.Lost(count, LogEvent.Loss.DatabaseBacklog) =>
      s"${count.shown} event(s) kept in the log file only: the database stayed unreachable"
    case LogEvent.What.ToolCalled(tool)                    => s"MCP tool `${tool.shown}`"
    case LogEvent.What.WritesCounted(table, change, count) =>
      s"${count.shown} ${word(change)} statement(s) on ${table.shown}, counted"

  private def word(change: LogEvent.Change): String = change match
    case LogEvent.Change.Insert   => "insert"
    case LogEvent.Change.Update   => "update"
    case LogEvent.Change.Delete   => "delete"
    case LogEvent.Change.Truncate => "truncate"

  private def shownAt(at: LogEvent.At): String = at.shown.take(23).replace('T', ' ')
