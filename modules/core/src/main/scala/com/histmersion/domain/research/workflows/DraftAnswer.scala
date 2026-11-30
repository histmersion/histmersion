package com.histmersion
package domain.research.workflows

import hearth.kindlings.optics.syntax.*
import com.histmersion.domain.research.Article
import com.histmersion.domain.research.Coverage
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.Title
import com.histmersion.lint.tolerated
import com.histmersion.lint.LintRule
import com.histmersion.util.problem.Problem
import com.histmersion.util.problem.Problem.Content
import com.histmersion.util.problem.Problem.Raw
import com.histmersion.util.problem.Problem.Where
import com.histmersion.util.problem.Text.sentence
import com.histmersion.domain.research.DraftMode
import com.histmersion.domain.research.Slug
import com.histmersion.domain.CompileArticle.combined
import com.histmersion.domain.AgentVerify
import com.histmersion.domain.research.workflows.Support
import com.histmersion.domain.research.workflows.Corpus
import com.histmersion.domain.CompileArticle.statusesSilent
import com.histmersion.domain.CompileArticle.cited
import com.histmersion.domain.CompileArticle.Last
import com.histmersion.domain.ReviewArticle
import com.histmersion.domain.research.workflows.Fix

final case class DraftAnswer(
    title: Title,
    summary: Article.SummaryText,
    body: Article.Body,
    section: Option[Article.Section] = None,
    reasons: List[Coverage.Reason] = Nil
)

object DraftAnswer:

  extension (a: DraftAnswer)
    @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
    @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
    def checkDraft(
        slug: Slug,
        mode: DraftMode,
        kind: Article.Kind,
        currentTitle: Option[Title],
        current: Article.Body,
        evidence: Support,
        filter: Article.Draft.Filter,
        corpus: Corpus,
        last: Last
    ): Either[List[Problem], (Article.Draft, List[Problem])] =
      val text = Article.Body(Option(a.body).map(_.value.trim).getOrElse(""))
      val section =
        a.section.map(s => Article.Section(s.value.trim)).filter(_.value.nonEmpty).filter(_ => mode == DraftMode.Extend)
      val title = currentTitle
        .orElse(Option(a.title).map(t => Title(t.value.trim)).filter(_.value.nonEmpty))
        .getOrElse(Title(slug.value))
      val newArticle = if currentTitle.isDefined || mode != DraftMode.Create then Nil
      else
        List(
          Option.when(Option(a.title).forall(_.value.trim.isEmpty))(Content.Answer(Content.Requirement.TitleGiven)),
          Option.when(Option(a.summary).forall(_.value.trim.isEmpty))(
            Content.Answer(Content.Requirement.ArticleSummary)
          )
        ).flatten
      val whole = combined(mode, current, text, section)
      val headings = Fix.headings(Fix.Body(text.value))
      val fatal: List[Problem] = List(
        Option.when(text.value.isEmpty)(Content.Answer(Content.Requirement.TextGiven)),
        whole.left.toOption
          .flatMap(_ => section)
          .map(s => Content.Answer(Content.Requirement.KnownHeading(Raw.of(s))))
      ).flatten ++ AgentVerify
        .linkProblems(AgentVerify.Text(text.value), Problem.Where("text"), corpus.isCitekey, corpus.isTarget) ++
        Option
          .when(headings.exists(h => h.trim.equalsIgnoreCase("sources cited")))(
            Content.Answer(Content.Requirement.NoSourcesCited)
          )
          .toList
      val body = whole.getOrElse(text)
      val mech = ReviewArticle.mechanical(
        slug,
        Snapshot.Kind((if mode == DraftMode.Create then kind else Article.Kind("index")).value),
        ReviewArticle.MechanicalBody(body.value),
        t => Slug.option(t.value).exists(corpus.isTarget),
        generated = ReviewArticle.MechanicalGenerated(true)
      )
      val citesHere = cited(text, corpus.isCitekey)
      val citesAll = cited(body, corpus.isCitekey).toSet
      val allowed = evidence.used.toSet ++ cited(current, corpus.isCitekey)
      val inFilter: Set[Citekey] = evidence.sources.map(_.citekey).toSet
      val stated = Option(a.reasons)
        .getOrElse(Nil)
        .map(r =>
          r.modify(_.citekey)
            .using(Citekey.unwrapped)
            .modify(_.reason)
            .using(w => Coverage.Rationale(Option(w).map(_.value.trim).getOrElse("")))
        )
      val reasonProblems = stated.flatMap { r =>
        if !inFilter(r.citekey) then Some(Content.Answer(Content.Requirement.ReasonForTabled(Raw.of(r.citekey))))
        else if citesAll(r.citekey) then Some(Content.Answer(Content.Requirement.ReasonForUncited(Raw.of(r.citekey))))
        else if r.reason.value.isEmpty then Some(Content.Answer(Content.Requirement.ReasonText(Raw.of(r.citekey))))
        else Coverage.Reason.merge(Map.empty, List(r)).left.toOption
      }
      val writerReasons = stated
        .filter(r => inFilter(r.citekey) && !citesAll(r.citekey) && r.reason.value.nonEmpty)
        .map(r =>
          r.citekey -> Coverage.Rationale(r.reason.value.replaceAll("\\s+", " ").take(Coverage.Reason.MaxChars))
        )
        .toMap
      val reasons = evidence.notUsed.filterNot(n => citesAll(n.citekey)).map(n => n.citekey -> n.reason).toMap ++
        writerReasons
      val unexplained = evidence.used.filterNot(ck => citesAll(ck) || reasons.contains(ck))
      val handWritten = Option
        .when(headings.exists(_.trim.toLowerCase.startsWith("not used")))(
          Content.Answer(Content.Requirement.NotUsedGenerated)
        )
        .toList ++
        Option
          .when(Coverage.hasMethodLine(text.value))(Content.Answer(Content.Requirement.MethodGenerated))
          .toList
      val soft: List[Problem] =
        mech
          .filter(_.problem.isUncitedParagraph)
          .take(3)
          .map(f => Content.Answer(Content.Requirement.ParagraphCited(Raw.of(f.quote)))) ++
          (if mode == DraftMode.Create then mech.filter(_.problem.isMissingSection).flatMap(_.problem.cause.shown)
           else Nil) ++
          mech.filter(_.kind.value == "language").flatMap(_.problem.cause.shown) ++
          citesHere.filterNot(allowed).map(ck => Content.Answer(Content.Requirement.ClaimTabled(Raw.of(ck)))) ++
          statusesSilent(body, corpus.statusOf) ++
          Option.when(citesHere.isEmpty)(Content.Answer(Content.Requirement.CitesNoSource)).toList ++
          newArticle.toList ++
          handWritten ++ reasonProblems ++
          unexplained.map(ck => Content.Answer(Content.Requirement.TabledAccounted(Raw.of(ck))))
      val problems = fatal ++ soft
      if fatal.nonEmpty || (soft.nonEmpty && !last.value) then Left(problems)
      else
        val summary = Option(a.summary).map(s => Article.SummaryText(s.value.trim)).filter(_.value.nonEmpty)
        val notUsed = reasons.toList.sortBy(_._1.value).map((ck, r) => s"$ck: $r") ++
          unexplained.map(ck => s"$ck: claims extracted but neither cited nor given a reason")
        Right(
          (
            Article.Draft(
              slug,
              mode,
              title,
              kind,
              Article.Draft.Text(text.value),
              summary,
              section,
              citesHere,
              notUsed.map(Article.Draft.NotUsed(_)),
              soft.map(p => Article.Draft.Problems(p.sentence)),
              filter,
              Coverage.Reason.list(reasons)
            ),
            soft.map(_.inside(Where("self-check")))
          )
        )
