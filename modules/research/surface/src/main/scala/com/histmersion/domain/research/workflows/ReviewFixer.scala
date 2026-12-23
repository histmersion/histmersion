package com.histmersion
package domain.research.workflows

import api.research.workflows.ReviewAnswer
import domain.automation.agents.{AgentDefinition, AgentRole, RunProgram, RunService, RunSteps, StepState}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ToolLoop}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, ArticleService, CritiqueService, Draft, DraftService, Pairing}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class ReviewFixer(
    canonical: Canonical.Source,
    answer: Answer[ReviewAnswer.Fixer],
    raw: RunSteps.Codec[ReviewAnswer.Fixer],
    codecs: ReviewArticle.Codecs,
    settings: Live[ReviewArticle.Settings],
    selection: FilterInferrer.Selection,
    records: ReviewRecords,
    site: ReviewFixer.Site
) extends ReviewArticle.Fixer:
  import ReviewFixer.{*, given}

  def fix(
      record: RunService.Record,
      round: Ledger.Round,
      snapshot: ReviewArticle.Snapshot,
      merged: ReviewArticle.Merged,
      ledger: Ledger,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, ReviewArticle.Fix] =
    val config = settings.current
    val rule = ReviewPanel.Rule(records.forRun(record), config.minRatio, config.reasonChars)
    val revise = Revising(site, record, snapshot)
    for
      model <- selection.forRun(record, AgentRole.Fixer)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      found <- current.definitions
        .find(_.name == AgentDefinition.ArticleFixer.name)
        .toRight(
          RunSteps.Halt.Fail(
            NonEmptyVector.one(
              Definition.Refused(ReviewPanelist.Words.file(AgentDefinition.ArticleFixer), Definition.Flaw.Unreadable)
            )
          )
        )
      system <- current.system(found, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      work = revise.work(merged, ledger)
      base = Numbers.turns(ToolLoop.Iteration.lift.carried(found.maxTurns))
      fixed <- models.checked(
        AgentDefinition.ArticleFixer,
        ReviewArticle.Step.fixer(round),
        model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = Text.message(Text.input(snapshot, merged, ledger, work, config)),
          tools = Vector.empty,
          answer = answer,
          maxIterations = Numbers.iterations(ReviewFix.turns(base, merged, config)),
          maxTokens = config.fixerMaxTokens
        ),
        raw = raw,
        codec = codecs.fix,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.ArticleFixer.tools
      )((said, attempt) =>
        ReviewFix.checked(said.transformInto[ReviewFix.Answer], merged, ledger, snapshot, revise, rule, attempt)
      )
    yield fixed

object ReviewFixer:
  final case class Site(
      articles: ArticleService,
      drafts: DraftService,
      critiques: CritiqueService,
      authorizer: Authorizer
  )

  given Transformer[ReviewAnswer.Text, Draft.Anchor] = Text.anchor(_)
  given Transformer[ReviewAnswer.Text, Draft.Passage] = Text.passage(_)

  final private class Revising(site: Site, record: RunService.Record, snapshot: ReviewArticle.Snapshot)
      extends ReviewFix.Revise:
    def revised(edits: Vector[Draft.Edit]): Either[Problems, ReviewFix.Revision] =
      reading {
        for
          checked <- site.drafts.checked(snapshot.slug, Draft.Edits(edits), Some(snapshot.kind))
          article <- stored
          pairing <- site.critiques.pairing(article.modify(_.body).setTo(checked.after))
          repair = pairing.repaired(checked.after)
          pairs <- site.critiques.checklist(article.modify(_.body).setTo(repair.body))
        yield ReviewFix.Revision(checked, repair.body, repair.applied, pairs)
      }

    def work(merged: ReviewArticle.Merged, ledger: Ledger): Vector[String] =
      reading {
        stored.flatMap(article => site.critiques.pairing(article.modify(_.body).setTo(snapshot.body)))
      }.fold(_ => Vector.empty, pairing => Text.work(merged, ledger, pairing))

    private def stored: Either[Problems, Article] =
      site.articles
        .load(snapshot.slug)
        .flatMap(_.toRight(NonEmptyVector.one(Article.Problem.Missing(snapshot.slug))))

    private def reading[A](work: => Either[Problems, A]): Either[Problems, A] =
      site.authorizer.lend(Grant.ResearchRead, record.row.starter.getOrElse(Principal.Anonymous))(work).flatten

  private object Numbers extends Newtype[Int, Pure]:
    private[ReviewFixer] def turns(iteration: ToolLoop.Iteration): ReviewPanel.Count =
      ReviewPanel.Count.lift.carried(carry(unwrap(lift.carried(iteration))))
    private[ReviewFixer] def iterations(count: ReviewPanel.Count): ToolLoop.Iteration =
      ToolLoop.Iteration.lift.carried(count)

  private object Text extends Newtype[String, Pure]:
    private[ReviewFixer] def anchor(text: ReviewAnswer.Text): Draft.Anchor = Draft.Anchor.lift.carried(text)
    private[ReviewFixer] def passage(text: ReviewAnswer.Text): Draft.Passage = Draft.Passage.lift.carried(text)
    private[ReviewFixer] def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))

    private[ReviewFixer] def work(
        merged: ReviewArticle.Merged,
        ledger: Ledger,
        pairing: Pairing
    ): Vector[String] =
      val stubborn = ledger.stubborn(Ledger.Entry.NotFixedCount(2)).map(_.finding.id).toSet
      val critiques = merged.findings
        .filter(finding => ReviewPanel.missingCritique(finding) && finding.pair.isDefined)
        .sortBy(finding => (!stubborn(finding.id), finding.severity != Ledger.Severity.Major))
        .flatMap(finding =>
          finding.pair.map { pair =>
            val flag =
              if stubborn(finding.id) then
                " [not fixed twice or more — the critique must sit in the same paragraph as the work it answers, both cited]"
              else ""
            s"- ${finding.id.shown}$flag: cite [[${pair.src.shown}]] and [[${pair.dst.shown}]] in the paragraph that states the claim" +
              Option(finding.quote.shown.trim).filter(_.nonEmpty).fold("")(quote => s" (\"${quote.take(120)}\")")
          }
        )
      val named = pairing.hits
        .filter(_.fix == Pairing.Fix.Judged)
        .map(hit =>
          s"- ${hit.where.shown}: names ${hit.named.shown} but cites only [[${hit.cited.shown}]]; " +
            s"if it means [[${hit.missing.shown}]], cite it there"
        )
      critiques ++ named

    private[ReviewFixer] def input(
        snapshot: ReviewArticle.Snapshot,
        merged: ReviewArticle.Merged,
        ledger: Ledger,
        work: Vector[String],
        config: ReviewArticle.Settings
    ): String =
      val notes = ledger.notes
      val findings = merged.findings.map(finding => ReviewPanelist.Words.findingText(finding, notes.get(finding.id)))
      val explain = merged.explainBack.fold("")(said => s"\n\nThe cold reader's explain-back: ${said.shown}")
      val history = ReviewPanelist.Words.ledgerText(
        Ledger(ledger.slug, ledger.entries.filterNot(_.status == Ledger.Status.Open), ledger.lessons, ledger.task),
        None,
        config
      )
      val closed =
        if history.isEmpty then ""
        else
          "\n\nWhat earlier passes closed, and the lessons — do not undo a fix, and follow every lesson:\n\n" + history
      val critiqueWork =
        if work.isEmpty then ""
        else
          "\n\nThe critique work, worked out by code from the checklist (a pair is answered when both sources are cited in one " +
            "paragraph, or set aside with a reason; code checks it after your edits, and appends a citekey itself where a paragraph " +
            "already names that work's author unambiguously):\n\n" + ReviewPanelist.Words.work(work.mkString("\n"))
      s"Answer every finding on the article [[${snapshot.slug.shown}]] — \"${snapshot.title.shown}\", kind ${snapshot.kind.shown} — " +
        "with edits to the text below (anchors copied from it exactly)" +
        (if snapshot.coverage.isDefined then ", and with `reasons` for the sources of its filter it leaves out"
         else "") +
        ".\n\n" + ReviewPanelist.Words.article(snapshot.body.shown) + ReviewPanelist.Words.generated(snapshot) +
        ReviewPanelist.Words.cited(snapshot) +
        s"\n\nThe open findings after pass ${merged.round.shown}:\n\n" +
        ReviewPanelist.Words.findings(findings.mkString("\n")) + explain + critiqueWork + closed
