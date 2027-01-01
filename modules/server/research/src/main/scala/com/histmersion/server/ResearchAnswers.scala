package com.histmersion
package server

import api.kernel.problem.{Problem as WireProblem}
import domain.kernel.problem.Problem
import domain.research.articles.{Article, ArticlesControllers, Coverage, Draft, FilterEffect, ImportControllers}
import domain.research.articles.review.Ledger
import kernel.boundary.text.Show.shown
import operations.registry.Answers

final class ResearchAnswers private (lower: Answers) extends Answers:
  def wire(problem: Problem): WireProblem = problem match
    case asked: ArticlesControllers.Problem    => ResearchAnswers.research(asked)
    case ImportControllers.Problem.Frontmatter =>
      UtilAnswers.entry(
        WireProblem.Group("article"),
        WireProblem.Case("Frontmatter"),
        WireProblem.Text("no YAML frontmatter in the note")
      )
    case ImportControllers.Problem.OldSlug(slug, current) =>
      UtilAnswers.entry(
        WireProblem.Group("article"),
        WireProblem.Case("OldSlug"),
        UtilAnswers.text(
          s"'${slug.shown}' was renamed to '${current.shown}' — import the note under '${current.shown}' instead"
        )
      )
    case missing: Article.Problem                   => ResearchAnswers.article(missing)
    case covered: Coverage.Problem                  => ResearchAnswers.coverage(covered)
    case recorded: FilterEffect.Refused             => ResearchAnswers.filterRecorded(recorded)
    case unreadable: Ledger.Problem                 => ResearchAnswers.ledger(unreadable)
    case drafted: Draft.Problem                     => ResearchAnswers.draft(drafted)
    case _ => lower.wire(problem)

object ResearchAnswers:
  def apply(): ResearchAnswers = new ResearchAnswers(LibraryAnswers())

  import UtilAnswers.{entry, text}

  private def article(problem: Article.Problem): WireProblem = problem match
    case Article.Problem.Missing(_) =>
      entry(WireProblem.Group("article"), WireProblem.Case("Missing"), WireProblem.Text("no article has this slug"))
    case Article.Problem.Stale(_, _) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Stale"),
        WireProblem.Text("the article changed since it was read; read it again")
      )
    case Article.Problem.Untitled =>
      entry(WireProblem.Group("article"), WireProblem.Case("Untitled"), WireProblem.Text("title: an article needs one"))
    case Article.Problem.Unkind(word) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unkind"),
        text(
          s"kind: '${word.shown}' is not an article kind (e.g. " +
            s"${Article.Kind.known.map(Article.Kind.word(_).shown).mkString(", ")})"
        )
      )
    case Article.Problem.InvalidNoteYear =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("InvalidNoteYear"),
        WireProblem.Text("the note's period must use historical years, never zero")
      )
    case Article.Problem.HalfPeriod =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("HalfPeriod"),
        WireProblem.Text("periodStart and periodEnd come together, or neither")
      )
    case Article.Problem.StandIn(_) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("StandIn"),
        WireProblem.Text("summary: a stand-in (placeholder, todo, lorem ipsum…) is no summary; omit it instead")
      )
    case Article.Problem.Unnamed(name) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unnamed"),
        text(s"reasons: '${name.shown}' is not a citekey (e.g. anthony2007)")
      )
    case Article.Problem.Overlong(citekey, length, most) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Overlong"),
        text(s"reasons.${citekey.shown}: coverage rationale ${length.shown} is above ${most.shown}")
      )
    case Article.Problem.UnknownStatus(statuses) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("UnknownStatus"),
        text(s"filter.status: ${statuses.toVector.map(_.shown).mkString(", ")} is no source status")
      )
    case Article.Problem.Inverted(_, _) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Inverted"),
        WireProblem.Text("filter: from comes after to")
      )
    case Article.Problem.Unanchored =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unanchored"),
        WireProblem.Text("filter: further searches need a query, topics or tags to belong to")
      )
    case Article.Problem.Sectionless(section) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Sectionless"),
        text(s"no article section '${section.shown}'")
      )
    case Article.Problem.Unsourced(name) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unsourced"),
        text(s"critiqueReasons: '${name.shown}' names no source")
      )
    case Article.Problem.OverlongCritique(src, dst, length, most) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("OverlongCritique"),
        text(s"critiqueReasons.${src.shown}>${dst.shown}: critique reason ${length.shown} is above ${most.shown}")
      )
    case Article.Problem.Undisputed(one, other) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Undisputed"),
        text(
          s"critiqueReasons: no challenges/refutes/updates/superseded_by edge joins [[${one.shown}]] and " +
            s"[[${other.shown}]] — a reason is for a recorded disagreement (add the edge first)"
        )
      )
    case Article.Problem.Unversioned(slug, id) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Unversioned"),
        text(s"no version id '${id.shown}' of article '${slug.shown}'")
      )
    case Article.Problem.Taken(slug) =>
      entry(WireProblem.Group("article"), WireProblem.Case("Taken"), text(s"slug '${slug.shown}' already exists"))
    case Article.Problem.Aliased(slug, other) =>
      entry(
        WireProblem.Group("article"),
        WireProblem.Case("Aliased"),
        text(s"slug '${slug.shown}' is an old slug of '${other.shown}', and still names it")
      )

  private def draft(problem: Draft.Problem): WireProblem = problem match
    case Draft.Problem.Undrafted =>
      entry(
        WireProblem.Group("draft"),
        WireProblem.Case("Undrafted"),
        WireProblem.Text("give exactly one of edits, body")
      )
    case Draft.Problem.Overdrafted =>
      entry(
        WireProblem.Group("draft"),
        WireProblem.Case("Overdrafted"),
        WireProblem.Text("give exactly one of edits, body")
      )

  private def ledger(problem: Ledger.Problem): WireProblem = problem match
    case Ledger.Problem.Unreadable(slug) =>
      entry(
        WireProblem.Group("review"),
        WireProblem.Case("Unreadable"),
        text(s"the review ledger of article '${slug.shown}' no longer reads; its history is kept as stored")
      )

  private def filterRecorded(problem: FilterEffect.Refused): WireProblem = problem match
    case FilterEffect.Refused.Recorded(slug) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("FilterRecorded"),
        UtilAnswers.text(s"[[${slug.shown}]] records a filter already; the proposal was not applied")
      )

  private def coverage(problem: Coverage.Problem): WireProblem = problem match
    case Coverage.Problem.Unrecorded(_) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("Unrecorded"),
        WireProblem.Text(
          "the article records no filter, so it has no generated coverage — set the filter it is compiled from: " +
            "histmersion article patch <slug> --filter-query … (or --filter-topics/--filter-tags), or patch_article " +
            "with `filter`"
        )
      )
    case Coverage.Problem.UnknownStatus(_, _) =>
      entry(
        WireProblem.Group("coverage"),
        WireProblem.Case("UnknownStatus"),
        WireProblem.Text("the article's stored filter names a status no source can have")
      )

  private def research(problem: ArticlesControllers.Problem): WireProblem = problem match
    case ArticlesControllers.Problem.Malformed(_) =>
      entry(
        WireProblem.Group("research"),
        WireProblem.Case("Malformed"),
        WireProblem.Text("the request names a citekey or a slug research cannot hold")
      )
