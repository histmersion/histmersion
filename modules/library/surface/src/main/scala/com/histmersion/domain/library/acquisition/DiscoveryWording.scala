package com.histmersion
package domain.library.acquisition

import api.kernel.problem.Problem as WireProblem
import api.library.acquisition.Discovered
import domain.kernel.problem.Problems
import kernel.Newtype
import kernel.boundary.text.Show.shown

import io.github.iltotore.iron.constraint.any.Pure

object DiscoveryWording:
  def identifier(problem: Identifier.Problem): WireProblem = problem match
    case Identifier.Problem.Blank =>
      entry(
        WireProblem.Case("IdentifierGiven"),
        Line.of("the identifier is empty — give a DOI, an arXiv id or a citekey")
      )
    case Identifier.Problem.Unrecognised(written) =>
      entry(
        WireProblem.Case("IdentifierKind"),
        Line.of(s"'${text(written)}' is neither a DOI, an arXiv id, nor a citekey")
      )
    case Identifier.Problem.NoDoi(written, purpose) =>
      val needs = purpose match
        case Identifier.Purpose.Lookup     => "no DOI recorded — nothing to look up upstream"
        case Identifier.Purpose.References => "no DOI — a reference list needs one"
        case Identifier.Purpose.Assessment => "no DOI — an assessment needs one"
        case Identifier.Purpose.Citations  => "no DOI — the papers citing it are found by DOI"
      entry(WireProblem.Case("DoiRecorded"), Line.of(s"'${text(written)}': $needs"))
    case Identifier.Problem.Unknown(name) =>
      entry(WireProblem.Case("Entity"), Line.of(s"No source '${name.shown}'"))

  def discovery(problem: Discovery.Problem): WireProblem = problem match
    case Discovery.Problem.QueryBlank =>
      entry(WireProblem.Case("QueryGiven"), Line.of("the query is empty — give the words to find"))
    case Discovery.Problem.NoArticle(url) =>
      entry(WireProblem.Case("NoArticle"), Line.of(s"'${text(url)}' names no Wikipedia article"))
    case Discovery.Problem.Changed(citekey) =>
      entry(
        WireProblem.Case("Changed"),
        Line.of(s"source '${citekey.shown}' changed while its upstream assessment was read")
      )

  def scholarly(problem: Scholarly.Problem): WireProblem = problem match
    case Scholarly.Problem.Answered(_, _, _, _) => entry(WireProblem.Case("Http"), said(problem))
    case Scholarly.Problem.Unreadable(_, _)     => entry(WireProblem.Case("Unreadable"), said(problem))
    case Scholarly.Problem.Missing(_, _)        => entry(WireProblem.Case("Missing"), said(problem))

  def failure(problems: Problems): Discovered.Text =
    Discovered.Text.lift.carried(
      Line.of(
        problems.toVector
          .map {
            case found: Scholarly.Problem => Discovered.Text.lift.carried(said(found)).shown
            case _                        => "the refresh met a problem the server logged"
          }
          .distinct
          .mkString("; ")
      )
    )

  private def said(problem: Scholarly.Problem): Line = problem match
    case Scholarly.Problem.Answered(upstream, address, status, answer) =>
      Line.of(s"${name(upstream)} answered HTTP ${status.shown} at ${address.shown} — ${answer.shown}")
    case Scholarly.Problem.Unreadable(upstream, address) =>
      Line.of(s"${name(upstream)}'s answer at ${address.shown} could not be read")
    case Scholarly.Problem.Missing(upstream, page) => Line.of(s"${name(upstream)} has no article '${page.shown}'")

  private def name(upstream: Scholarly.Upstream): String = upstream match
    case Scholarly.Upstream.Openalex        => "OpenAlex"
    case Scholarly.Upstream.Crossref        => "Crossref"
    case Scholarly.Upstream.SemanticScholar => "Semantic Scholar"
    case Scholarly.Upstream.Wikipedia       => "Wikipedia"
    case Scholarly.Upstream.RetractionWatch => "Retraction Watch"

  private def text(written: Work.Written): String = Discovered.Text.lift.carried(written).shown

  private def entry(problemCase: WireProblem.Case, line: Line): WireProblem =
    WireProblem(WireProblem.Group("acquire"), problemCase, WireProblem.Text.lift.carried(line))

  private type Line = Line.T
  private object Line extends Newtype[String, Pure]:
    private[DiscoveryWording] def of(text: String): Line = carry(text)
