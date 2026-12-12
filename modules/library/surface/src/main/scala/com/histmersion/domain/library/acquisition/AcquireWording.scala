package com.histmersion
package domain.library.acquisition

import api.kernel.problem.Problem as WireProblem
import api.library.acquisition.{Discovered, Ingested}
import domain.library.Citekey
import kernel.Newtype
import kernel.boundary.text.Show
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object AcquireWording:
  def problem(problem: Acquiring.Problem): WireProblem = problem match
    case Acquiring.Problem.NoRecord(asked) =>
      entry(
        WireProblem.Case("UpstreamRecord"),
        Line.of(
          s"'${text(asked)}': no upstream record (OpenAlex and Crossref both miss it) — check the identifier, or " +
            "pass --citekey to create the source anyway and fill the metadata in by hand"
        )
      )
    case Acquiring.Problem.LegalOnly =>
      entry(WireProblem.Case("LegalOnly"), Line.of("only legal open-access copies may be fetched"))

  def step(step: Acquiring.Step): Ingested.Step =
    Ingested.Step(
      detail = Discovered.Text.lift.carried(detail(step)),
      ok = step.ok match
        case Acquiring.Step.Ok.Passed => Ingested.Ok(literal = true)
        case Acquiring.Step.Ok.Failed => Ingested.Ok(literal = false)
      ,
      step = Discovered.Text.lift.carried(name(step))
    )

  def dropIn(citekey: Citekey): Discovered.Text =
    Discovered.Text.lift.carried(
      Line.of(
        "No legal open-access PDF exists for this one. Get it through institutional access, an interlibrary loan " +
          s"or the author, then run: histmersion ingest <file.pdf> --citekey ${citekey.shown}"
      )
    )

  private def name(step: Acquiring.Step): Line = step match
    case Acquiring.Step.Metadata(_, _, _)                                                       => Line.of("metadata")
    case Acquiring.Step.LegalOnly                                                               => Line.of("legal-only")
    case Acquiring.Step.Fetched(_, _) | Acquiring.Step.Skipped(_, _) | Acquiring.Step.Missed(_) => Line.of("fetch")
    case Acquiring.Step.Answered(_)                                                             => Line.of("chain")
    case Acquiring.Step.References(_, _)                                                        => Line.of("references")
    case Acquiring.Step.Stored(_, _)                                                            => Line.of("store")
    case Acquiring.Step.Licensed(_)                                                             => Line.of("licence")
    case Acquiring.Step.Acquire(_)                                                              => Line.of("acquire")
    case Acquiring.Step.Assessed(_, _)                                                          => Line.of("assess")

  private def detail(step: Acquiring.Step): Line = step match
    case Acquiring.Step.Metadata(Some(work), _, _) =>
      Line.of(
        s"${work.title.fold("(untitled)")(text(_))} (${work.year.fold("?")(_.shown)}), " +
          s"${work.citedBy.fold("0")(text(_))} citation(s)"
      )
    case Acquiring.Step.Metadata(None, doi, asked) =>
      Line.of(s"no upstream record for ${doi.fold(text(asked))(text(_))}")
    case Acquiring.Step.LegalOnly =>
      Line.of("the legal chain only: the fetchers the config marks unauthorised were not asked")
    case Acquiring.Step.Fetched(copy, replacing) =>
      Line.of(
        s"${text(copy.source)}: ${text(copy.bytes.size)} bytes" +
          copy.host.fold("")(host => s" from ${text(host)}") +
          (if text(copy.extension) == "xml" then " (JATS full text — no PDF is published)" else "") +
          copy.licence.fold("")(licence => s", licence ${text(licence).trim}") +
          replacing.fold("")(original => s" (replacing ${had(original)}: --refetch)")
      )
    case Acquiring.Step.Skipped(citekey, original) =>
      Line.of(
        s"skipped: `${citekey.shown}` already has ${had(original)} — `--refetch` fetches and converts it again"
      )
    case Acquiring.Step.Missed(key) =>
      Line.of(s"no legal open-access PDF found for ${keyed(key)}")
    case Acquiring.Step.Answered(answers) =>
      Line.of(answers.map(answer => s"${text(answer.fetcher)}: ${said(answer.said)}").mkString("; "))
    case Acquiring.Step.References(listed, resolved) =>
      Line.of(s"${text(listed)} reference(s), ${text(resolved)} resolve to stored sources")
    case Acquiring.Step.Stored(created, job) =>
      val verb = created match
        case Acquiring.Created.New      => "created"
        case Acquiring.Created.Existing => "updated"
      Line.of(
        job.fold(s"$verb source from metadata — no file was acquired, so there is nothing to convert")(id =>
          s"$verb source from metadata; queued OCR job ${id.shown} — poll `job_status`"
        )
      )
    case Acquiring.Step.Licensed(licence)                           => Line.of(s"recorded ${text(licence)}")
    case Acquiring.Step.Acquire(BrowserAcquiring.Offered.Added(id)) =>
      Line.of(s"open access, but no script may download it — acquisition item #${text(id)}: download it in the browser")
    case Acquiring.Step.Acquire(BrowserAcquiring.Offered.Existing(id)) =>
      Line.of(s"acquisition item #${text(id)} names this DOI — left open: no file was acquired")
    case Acquiring.Step.Assessed(verdict, applied) =>
      Line.of(
        text(verdict.wire) + applied.fold("")(status => s" → status=${DiscoveryControllers.status(status).shown}")
      )

  private def had(original: Acquiring.Original): String = original match
    case Acquiring.Original.Converted      => "a converted body"
    case Acquiring.Original.Stored(sha256) => s"a stored original (sha256 ${text(sha256).take(12)}…)"

  private def keyed(key: Acquiring.Key): String = key match
    case Acquiring.Key.Doi(doi)       => s"doi:${text(doi)}"
    case Acquiring.Key.Arxiv(id)      => s"arxiv:${text(id)}"
    case Acquiring.Key.Named(citekey) => citekey.shown

  private def said(said: Fetching.Said): String = said match
    case Fetching.Said.Missed(absence, failure)  => s"${missed(absence)} — ${failed(failure)}"
    case Fetching.Said.Refused(refusal, failure) => s"refused — ${refused(refusal)}: ${failed(failure)}"
    case Fetching.Said.Withheld                  => "not asked — the settings mark it unauthorised"
    case Fetching.Said.Failed                    => "failed — the plugin's call did not complete"

  private def missed(absence: Fetching.Absence): String = absence match
    case Fetching.Absence.NoIdentifier => "no identifier it reads"
    case Fetching.Absence.NotHeld      => "no copy"
    case Fetching.Absence.Unanswered   => "no answer"
    case Fetching.Absence.RateLimited  => "asked to wait"
    case Fetching.Absence.Unconfigured => "not configured"

  private def refused(refusal: Fetching.Refusal): String = refusal match
    case Fetching.Refusal.BotChallenge   => "a bot challenge"
    case Fetching.Refusal.LendingOnly    => "lent only"
    case Fetching.Refusal.NoEntitlement  => "no entitlement"
    case Fetching.Refusal.LicenceForbids => "the licence forbids it"

  private def failed(failure: Fetching.Failure): String = failure match
    case Fetching.Failure.Unreachable     => "the upstream could not be reached"
    case Fetching.Failure.RateLimited     => "the upstream asked to slow down"
    case Fetching.Failure.Refused(reason) => text(reason)
    case Fetching.Failure.NotFound        => "the upstream holds nothing for it"
    case Fetching.Failure.Invalid(field)  => s"${text(field)} is required"
    case Fetching.Failure.Broken          => "the plugin could not do its work"

  private def text[A](value: A)(using Show[A]): String = value.shown

  private def entry(problemCase: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("acquire"), problemCase, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[AcquireWording] def of(text: String): Line = carry(text)
