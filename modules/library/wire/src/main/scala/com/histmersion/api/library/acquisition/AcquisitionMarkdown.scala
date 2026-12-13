package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

object AcquisitionMarkdown:
  def of[I, O](declared: AcquisitionOperations[I, O], answer: O): Markdown = declared match
    case AcquisitionOperations.List       => Markdown.lines(worklistLines(answer))
    case AcquisitionOperations.Add        => Markdown.lines(Vector(s"added: ${line(answer)}"))
    case AcquisitionOperations.Edit       => Markdown.lines(Vector(s"changed: ${line(answer)}"))
    case AcquisitionOperations.Remove     => Markdown.lines(Vector(s"removed: ${line(answer)}"))
    case AcquisitionOperations.Export     => Markdown.lines(Vector(answer.shown))
    case AcquisitionOperations.Candidates => Markdown.lines(candidateLines(answer))
    case AcquisitionOperations.Mark       =>
      Markdown.lines(Vector(s"${answer.updated.shown} candidate(s) marked ${answer.state.shown}."))
    case AcquisitionOperations.Watches =>
      Markdown.lines(
        answer.map(w => s"- ${w.index.shown} ${w.kind.shown} `${w.subject.shown}`: ${w.lastFound.shown} found")
      )
    case AcquisitionOperations.State =>
      Markdown.lines(
        Vector(
          s"### Research state: ${answer.totals.owner.shown} wait for you · ${answer.totals.agents.shown} the agents will handle"
        ) ++
          answer.items.map {
            case Research.Item.Decision(approval, _)     => s"- decision #${approval.id.shown}: ${approval.kind.shown}"
            case Research.Item.Task(item, text, _, _, _) => s"- task #${item.shown}: ${text.shown}"
            case Research.Item.PausedRun(run, pipeline, _, _, _) => s"- run ${run.shown} (${pipeline.shown}) paused"
            case Research.Item.Acquisition(item, text, judged, _, tries, _, _) =>
              s"- acquisition #${item.shown}: ${text.shown} — ${verdict(judged)} · ${tries.shown} tries"
          }
      )
    case AcquisitionOperations.Why =>
      Markdown.lines(
        Vector(s"### Acquisition #${answer.item.shown}", "", answer.text.shown, "", verdict(answer.verdict)) ++
          answer.attempts.flatMap(a =>
            Vector("", s"- ${a.at.shown} · ${a.trigger.toString} · ${outcome(a.outcome)}") ++
              a.answers.map(answer =>
                s"  - ${answer.fetcher.shown}: ${answer.said.toString} — ${answer.why.text.shown}"
              )
          )
      )

  private def worklistLines(list: Worklist.Listed): Vector[String] =
    val topics = list.items.map(_.topic).distinct
    Vector(s"### ${list.list.shown} (${list.items.size} item(s))") ++ topics.flatMap { topic =>
      Vector("", s"**${topic.fold("(no topic)")(_.shown)}**") ++
        list.items.filter(_.topic == topic).flatMap { item =>
          val box = if item.status == Worklist.Status("done") then "[x]" else "[ ]"
          val row =
            s"- $box ${item.text.shown}" + item.reason.fold("")(why => s" — _${why.shown}_") + s"  `#${item.id.shown}`"
          Vector(row) ++ list.checks.find(_.item == item.id).map(check => s"  - _${check.reason.shown}_")
        }
    }

  private def line(item: Worklist): String =
    val box = if item.status == Worklist.Status("done") then "[x]" else "[ ]"
    s"$box ${item.text.shown}  `#${item.id.shown}`" + item.reason.fold("")(why => s" — _${why.shown}_")

  private def candidateLines(page: Candidate.Listed): Vector[String] =
    val goal = page.goal.fold(" (every goal)")(goal => s" for goal `${goal.shown}`")
    Vector(
      s"# Candidates$goal — ${page.state.shown}",
      "",
      "Counts: " + (if page.counts.isEmpty then "none yet"
                    else page.counts.map(c => s"${c.count.shown} ${c.state.shown}").mkString(", ")) + ".",
      ""
    ) ++
      (if page.candidates.isEmpty then Vector(s"No ${page.state.shown} candidates.")
       else
         page.candidates.flatMap { c =>
           val author =
             c.authors.headOption.fold("")(a => s"${a.shown}${if c.authors.size > 1 then " et al." else ""}, ")
           val details = s"$author${c.year.fold("n.d.")(_.shown)}${c.venue.fold("")(v => s", ${v.shown}")}"
           val access = if c.isOa == Candidate.OpenAccess(literal = true) then " · open access" else ""
           val target = if page.goal.isEmpty then s" · goal `${c.goal.shown}`" else ""
           Vector(
             s"- **#${c.id.shown}** `${c.doi.shown}` — ${c.title.shown} ($details)$access$target",
             "  found by " + c.foundBy.map(_.shown).mkString("; ") + s" · first seen ${c.firstSeen.shown.take(10)}"
           ) ++
             c.abstractText.map(a => s"  ${a.shown}").toVector
         }) ++ page.next.toVector.flatMap(next => Vector("", s"More: `--offset ${next.shown}`."))

  private def verdict(v: Research.Verdict): String = v match
    case Research.Verdict.Unchecked(due)     => s"Not checked under the current providers yet; due ${due.shown}"
    case Research.Verdict.Converting(source) =>
      "A copy was found" + source.fold("")(s => s" (${s.shown})") + "; it is being converted"
    case Research.Verdict.Retrying(failures, next, _) =>
      s"No answer from a provider (${failures.shown} tries); tried again ${next.shown}"
    case Research.Verdict.Stuck(failures, since, _) =>
      s"No answer from a provider since ${since.shown} (${failures.shown} tries)"
    case Research.Verdict.ManualDownload(_) =>
      "Open access exists, but a script may not download it: download it in the browser"
    case Research.Verdict.Borrow              => "Only a lending copy was found: borrow it"
    case Research.Verdict.NoFreeCopy(recheck) =>
      s"No free legal copy found: buy or borrow (checked again ${recheck.shown})"
    case Research.Verdict.NoIdentifier => "No DOI or arXiv id: add one so the providers can be asked"

  private def outcome(o: Research.Outcome): String = o match
    case Research.Outcome.Closed(citekey)   => s"in the corpus as [[${citekey.shown}]]"
    case Research.Outcome.Fetched(source)   => s"copy found (${source.shown})"
    case Research.Outcome.NoCopy            => "no copy"
    case Research.Outcome.Failed(why)       => why.toVector.map(_.text.shown).mkString("; ")
    case Research.Outcome.OldCheck(note, _) => note.fold("old check")(_.shown)

  def exportText(items: Vector[Worklist]): Worklist.Document =
    val preamble = items.filter(_.topic.isEmpty).map(_.text.shown).filter(_.trim.nonEmpty)
    val head = if preamble.nonEmpty then preamble.mkString("\n\n")
    else
      "# 📥 ACQUIRE — the acquisition queue\n\nWhat to buy / borrow / download → Calibre. `[ ]` = to get · `[x]` = done.\n\n---"
    val topical = items.filter(_.topic.isDefined)
    val groups = topical
      .map(_.topic)
      .distinct
      .sortBy(topic => topical.filter(_.topic == topic).map(_.id).min)
      .map(topic => (topic, topical.filter(_.topic == topic)))
    var previous = Vector.empty[String]
    val blocks = Vector.newBuilder[String]
    blocks += head
    groups.foreach { (topic, grouped) =>
      val path = topic.toVector.flatMap(_.shown.split(" > ", -1).toVector.filter(_.nonEmpty))
      val first = path.indices.find(i => previous.lift(i) != Some(path(i))).getOrElse(path.size - 1).max(0)
      val headings =
        path.indices.drop(first).map(i => if path(i).startsWith("**") then path(i) else s"${"#" * (i + 2)} ${path(i)}")
      previous = path
      val body = grouped
        .sortBy(_.id)
        .map { item =>
          if item.status == Worklist.Status("note") then item.text.shown
          else s"- [${if item.status == Worklist.Status("done") then "x" else " "}] ${item.text.shown}"
        }
        .mkString("\n")
      blocks += (headings.mkString("\n\n") + "\n" + body)
    }
    Worklist.Document.lift.carried(Markdown.lines(Vector(blocks.result().mkString("\n\n") + "\n")))
