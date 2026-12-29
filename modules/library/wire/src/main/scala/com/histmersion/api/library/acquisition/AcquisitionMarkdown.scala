package com.histmersion
package api.library.acquisition

import api.kernel.Markdown
import kernel.boundary.text.Show.shown

object AcquisitionMarkdown:
  def of[I, O](declared: AcquisitionOperations[I, O], answer: O): Markdown = declared match
    case AcquisitionOperations.List       => Markdown.lines(worklistLines(answer))
    case AcquisitionOperations.Add        => Markdown.lines(Vector(s"added: ${line(answer)}"))
    case AcquisitionOperations.Candidates => Markdown.lines(candidateLines(answer))
    case AcquisitionOperations.Mark       =>
      Markdown.lines(Vector(s"${answer.updated.shown} candidate(s) marked ${answer.state.shown}."))
    case AcquisitionOperations.Watches =>
      Markdown.lines(
        answer.map(w => s"- ${w.index.shown} ${w.kind.shown} `${w.subject.shown}`: ${w.lastFound.shown} found")
      )
    case AcquisitionOperations.State => Markdown.lines(stateLines(answer))
    case AcquisitionOperations.Why   =>
      Markdown.lines(
        Vector(s"### Acquisition #${answer.item.shown}", "", answer.text.shown, "", verdict(answer.verdict)) ++
          answer.attempts.flatMap(a =>
            Vector("", s"- ${a.at.shown} · ${a.trigger.toString} · ${outcome(a.outcome)}") ++
              a.answers.map(answer =>
                s"  - ${answer.fetcher.shown}${answer.standing.note}: ${answer.said.toString} — ${answer.why.text.shown}"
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

  private def stateLines(state: Research.State): Vector[String] =
    def group(title: String, items: Vector[Research.Item]): Vector[String] =
      Vector("", s"**$title**") ++ items.map(item => s"- ${stateLine(item)}")
    val owners = state.steps.flatMap(step => group(heading(step), state.taking(step)))
    val agents = state.whens.flatMap(when => group(heading(when), state.due(when)))
    Vector(
      s"### Research state: ${state.totals.owner.shown} wait for you · ${state.totals.agents.shown} the agents will handle"
    ) ++
      (if owners.isEmpty then Vector("", "_Nothing waits for you._")
       else Vector("", "#### Waiting for you") ++ owners) ++
      (if agents.isEmpty then Vector.empty else Vector("", "#### The agents will handle") ++ agents)

  private def stateLine(item: Research.Item): String = item match
    case Research.Item.Decision(approval, _) =>
      s"decision #${approval.id.shown}: ${approval.kind.shown}" + approval.subject.fold("")(s => s" (${s.shown})") +
        s", waiting since ${approval.createdAt.shown}"
    case Research.Item.Task(item, text, _, _, _)                   => s"task #${item.shown}: ${firstLine(text)}"
    case Research.Item.PausedRun(run, pipeline, cause, resumes, _) =>
      s"run ${run.shown} (${pipeline.shown}) paused" + cause.fold("")(c => s": ${c.text.shown}") +
        resumes.fold("")(at => s"; resumes ${at.shown}")
    case Research.Item.Acquisition(item, text, judged, last, tries, _, _) =>
      s"acquisition #${item.shown}: ${firstLine(text)} — ${verdict(judged)}" +
        last.fold("")(at => s" · last check ${at.shown}") + s" · ${tries.shown} tries"

  private def firstLine(text: Worklist.Text): String = text.shown.linesIterator.take(1).mkString

  private def heading(step: Research.Step): String = step match
    case Research.Step.Decide              => "Decide"
    case Research.Step.DownloadInBrowser   => "Download in the browser"
    case Research.Step.Borrow              => "Borrow"
    case Research.Step.BuyOrBorrow         => "No free legal copy found: buy or borrow"
    case Research.Step.AddIdentifier       => "Add an identifier"
    case Research.Step.LookAtStuckProvider => "Look at a stuck provider"
    case Research.Step.ResumeRun           => "Resume a paused run"
    case Research.Step.DoTask              => "Do a task"

  private def heading(when: Research.When): String = when match
    case Research.When.Now   => "Now"
    case Research.When.Today => "Today"
    case Research.When.Later => "Later"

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
    case Research.Outcome.Closed(citekey)             => s"in the corpus as [[${citekey.shown}]]"
    case Research.Outcome.Fetched(source)             => s"copy found (${source.shown})"
    case Research.Outcome.NoCopy                      => "no copy"
    case Research.Outcome.Failed(why)                 => why.toVector.map(_.text.shown).mkString("; ")
    case Research.Outcome.OldCheck(note, _)           => note.fold("old check")(_.shown)
    case found @ Research.Outcome.Unreadable(_, _, _) => Research.Outcome.unreadable(found)
