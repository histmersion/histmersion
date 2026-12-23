package com.histmersion
package domain.research.workflows

import api.research.workflows.ReviewAnswer
import domain.automation.agents.{AgentDefinition, AgentRole, RunProgram, RunService, RunSteps, StepState, ToolName}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ModelRef, ToolLoop}
import domain.research.articles.Critique
import domain.research.articles.review.Ledger
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.registry.ToolInput
import util.jobs.RunJobs
import util.nonempty.NonEmptyVector
import util.runtime.Live

import hearth.kindlings.optics.syntax.*
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

import java.util.Locale

final class ReviewPanelist(
    canonical: Canonical.Source,
    answers: ReviewPanelist.Answers,
    codecs: ReviewArticle.Codecs,
    settings: Live[ReviewArticle.Settings],
    selection: FilterInferrer.Selection,
    records: ReviewRecords
) extends ReviewArticle.Panel:
  import ReviewPanelist.{*, given}

  def full(
      record: RunService.Record,
      round: Ledger.Round,
      snapshot: ReviewArticle.Snapshot,
      ledger: Ledger,
      confirming: ReviewArticle.Confirming,
      steps: RunSteps,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, Vector[ReviewArticle.Report]] =
    val config = settings.current
    val rule = ReviewPanel.Rule(records.forRun(record), config.minRatio, config.reasonChars)
    val shown = Words.shownPairs(snapshot.critiques, config)
    val critiques = ReviewPanel.Critiques(
      pairs = snapshot.critiques,
      shown = if confirming == ReviewArticle.Confirming.Confirming then Vector.empty else shown,
      full = ReviewPanel.Full.Full
    )
    val inCorpus = snapshot.cited.filter(_.title.isDefined).map(_.citekey)
    val spots = ReviewPanel.Spots(ReviewPanel.spotsRequired(config.spotChecks, inCorpus), snapshot.cited.map(_.citekey))
    def prior(reviewer: Ledger.Reviewer) =
      ReviewPanel.Prior(ledger.open.filter(_.finding.reviewer == reviewer).map(_.finding), snapshot.body)
    val user = Words.review(snapshot, config) + Words.confirming(confirming)
    for
      rules <- asking(record, AgentDefinition.ArticleRulesReviewer, AgentRole.Reviewer)
      cold <- asking(record, AgentDefinition.ArticleColdReader, AgentRole.ColdReader)
      skeptic <- asking(record, AgentDefinition.ArticleSkeptic, AgentRole.Skeptic)
      reports <- steps.parallel(
        Vector(
          models.branch(
            AgentDefinition.ArticleRulesReviewer,
            ReviewArticle.Step.panel(Ledger.Reviewer.Rules, round),
            rules.model,
            rules.question(
              Words.message(
                user + Words.ledger(ledger, None, Lookups.Lookups, config) + Words.cited(snapshot) +
                  Words.reasons(snapshot, config)
              ),
              answers.rules,
              config
            ),
            raw = answers.rulesRaw,
            codec = codecs.report,
            retries = StepState.MaxRetries.lift.carried(config.steps.retries),
            limit = config.limit,
            allowed = rules.allowed
          )((answer, attempt) =>
            ReviewPanel.rules(
              answer.transformInto[ReviewPanel.Rules],
              attempt,
              prior(Ledger.Reviewer.Rules),
              spots,
              critiques,
              rule
            )
          ),
          models.branch(
            AgentDefinition.ArticleColdReader,
            ReviewArticle.Step.panel(Ledger.Reviewer.ColdReader, round),
            cold.model,
            cold.question(
              Words.message(user + Words.ledger(ledger, Some(Ledger.Reviewer.ColdReader), Lookups.Text, config)),
              answers.coldReader,
              config
            ),
            raw = answers.coldReaderRaw,
            codec = codecs.report,
            retries = StepState.MaxRetries.lift.carried(config.steps.retries),
            limit = config.limit,
            allowed = cold.allowed
          )((answer, attempt) =>
            ReviewPanel.coldReader(
              answer.transformInto[ReviewPanel.ColdReader],
              attempt,
              prior(Ledger.Reviewer.ColdReader),
              rule
            )
          ),
          models.branch(
            AgentDefinition.ArticleSkeptic,
            ReviewArticle.Step.panel(Ledger.Reviewer.Skeptic, round),
            skeptic.model,
            skeptic.question(
              Words.message(
                user + Words.ledger(ledger, None, Lookups.Lookups, config) + Words.cited(snapshot) +
                  Words.checklist(shown, confirming)
              ),
              answers.skeptic,
              config
            ),
            raw = answers.skepticRaw,
            codec = codecs.report,
            retries = StepState.MaxRetries.lift.carried(config.steps.retries),
            limit = config.limit,
            allowed = skeptic.allowed
          )((answer, attempt) =>
            ReviewPanel.skeptic(
              answer.transformInto[ReviewPanel.Skeptic],
              attempt,
              prior(Ledger.Reviewer.Skeptic),
              critiques,
              rule
            )
          )
        )
      )
      _ <- ReviewPanel
        .unverified(reports, spots)
        .fold[Either[RunSteps.Halt, Unit]](Right(()))(line =>
          steps.observations.warning(RunJobs.Warning.lift.carried(line)).left.map(RunSteps.Halt.Fail(_))
        )
    yield reports

  def recheck(
      record: RunService.Record,
      round: Ledger.Round,
      snapshot: ReviewArticle.Snapshot,
      ledger: Ledger,
      edited: ReviewArticle.Edited,
      steps: RunSteps,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, Vector[Ledger.Recheck]] =
    val config = settings.current
    val rule = ReviewPanel.Rule(records.forRun(record), config.minRatio, config.reasonChars)
    val who = Ledger.Reviewer.panel.filter(reviewer => ledger.claimed(reviewer).nonEmpty)
    val askings = who.map(reviewer => asking(record, definitionOf(reviewer), roleOf(reviewer)).map(reviewer -> _))
    RunSteps.combined(askings).flatMap { asked =>
      def branch(reviewer: Ledger.Reviewer, asking: Asking) =
        val claimed = ledger.claimed(reviewer)
        val prior = ReviewPanel.Prior(claimed.map(_.finding), snapshot.body)
        val turns = Words.turns(asking.turns, config.recheckTurns, claimed.size)
        models.branch(
          definitionOf(reviewer),
          ReviewArticle.Step.recheck(reviewer, round),
          asking.model,
          asking
            .modify(_.turns)
            .setTo(turns)
            .question(
              Words.message(Words.recheck(snapshot, reviewer, ledger, claimed, edited, config)),
              answers.recheck,
              config
            ),
          raw = answers.recheckRaw,
          codec = codecs.recheck,
          retries = StepState.MaxRetries.lift.carried(config.steps.retries),
          limit = config.limit,
          allowed = asking.allowed
        )((answer, attempt) =>
          ReviewPanel.recheck(
            reviewer,
            answer.transformInto[ReviewPanel.Recheck],
            attempt,
            prior,
            edited.text,
            snapshot.critiques,
            rule
          )
        )
      asked match
        case Vector((first, one))                => steps.parallel(Vector(branch(first, one)))
        case Vector((first, one), (second, two)) => steps.parallel(Vector(branch(first, one), branch(second, two)))
        case Vector((first, one), (second, two), (third, three)) =>
          steps.parallel(Vector(branch(first, one), branch(second, two), branch(third, three)))
        case _ => Right(Vector.empty)
    }

  private def asking(
      record: RunService.Record,
      definition: AgentDefinition[?],
      role: AgentRole
  ): Either[RunSteps.Halt, Asking] =
    for
      model <- selection.forRun(record, role)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      found <- current.definitions
        .find(_.name == definition.name)
        .toRight(
          RunSteps.Halt.Fail(NonEmptyVector.one(Definition.Refused(Words.file(definition), Definition.Flaw.Unreadable)))
        )
      system <- current.system(found, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
    yield Asking(
      model,
      ToolLoop.System.lift.carried(system),
      ToolLoop.Iteration.lift.carried(found.maxTurns),
      definition.tools.filter(found.tools.contains)
    )

object ReviewPanelist:
  def shape[A](using schema: KindlingsSchema[A]): Answer.Shape =
    Answer.Shape(Answer.Schema.lift.carried(ToolInput.named(schema.schema)), None)

  final case class Answers(
      rules: Answer[ReviewAnswer.Rules],
      rulesRaw: RunSteps.Codec[ReviewAnswer.Rules],
      coldReader: Answer[ReviewAnswer.ColdReader],
      coldReaderRaw: RunSteps.Codec[ReviewAnswer.ColdReader],
      skeptic: Answer[ReviewAnswer.Skeptic],
      skepticRaw: RunSteps.Codec[ReviewAnswer.Skeptic],
      recheck: Answer[ReviewAnswer.Recheck],
      recheckRaw: RunSteps.Codec[ReviewAnswer.Recheck]
  )

  final private[workflows] case class Asking(
      model: ModelRef,
      system: ToolLoop.System,
      turns: ToolLoop.Iteration,
      allowed: Vector[ToolName]
  ):
    def question[A](prompt: Message.Text, answer: Answer[A], config: ReviewArticle.Settings): ToolLoop.Step[A] =
      ToolLoop.Step(
        system = system,
        prompt = prompt,
        tools = Vector.empty,
        answer = answer,
        maxIterations = turns,
        maxTokens = config.steps.maxTokens
      )

  enum Lookups derives CanEqual:
    case Lookups, Text

  private[workflows] def definitionOf(reviewer: Ledger.Reviewer): AgentDefinition[?] = reviewer match
    case Ledger.Reviewer.ColdReader                         => AgentDefinition.ArticleColdReader
    case Ledger.Reviewer.Skeptic                            => AgentDefinition.ArticleSkeptic
    case Ledger.Reviewer.Rules | Ledger.Reviewer.Mechanical => AgentDefinition.ArticleRulesReviewer

  private[workflows] def roleOf(reviewer: Ledger.Reviewer): AgentRole = reviewer match
    case Ledger.Reviewer.ColdReader                         => AgentRole.ColdReader
    case Ledger.Reviewer.Skeptic                            => AgentRole.Skeptic
    case Ledger.Reviewer.Rules | Ledger.Reviewer.Mechanical => AgentRole.Reviewer

  private object Flag extends Newtype[Boolean, Pure]:
    private[ReviewPanelist] def fixed(said: ReviewAnswer.Fixed): Ledger.Check.Fixed =
      if unwrap(lift.carried(said)) then Ledger.Check.Fixed.Fixed else Ledger.Check.Fixed.Unfixed

  given Transformer[ReviewAnswer.Fixed, Ledger.Check.Fixed] = Flag.fixed(_)

  private[workflows] object Words extends Newtype[String, Pure]:
    private[workflows] def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))

    private[workflows] def file(definition: AgentDefinition[?]): Definition.File =
      Definition.File.lift.carried(carry(s"agents/${definition.name.shown}.md"))

    private[workflows] def turns(
        most: ToolLoop.Iteration,
        recheck: ReviewPanel.Count,
        findings: Int
    ): ToolLoop.Iteration =
      val asked = ReviewPanel.Count.number(recheck) + findings
      ToolLoop.Iteration.lift.carried(Numbers.of(asked.min(Numbers.read(most)).max(1)))

    private enum Tag(private[workflows] val name: String):
      case Article extends Tag("article")
      case Generated extends Tag("generated-sections")
      case Cited extends Tag("cited-sources")
      case Reasons extends Tag("critique-reasons")
      case Checklist extends Tag("critique-checklist")
      case Ledger extends Tag("review-ledger")
      case ToCheck extends Tag("findings-to-check")
      case Edited extends Tag("edited-passages")
      case Work extends Tag("critique-work")
      case Findings extends Tag("open-findings")

    private[workflows] def article(body: String): String = data(Tag.Article, body)
    private[workflows] def work(body: String): String = data(Tag.Work, body)
    private[workflows] def findings(body: String): String = data(Tag.Findings, body)

    private def data(tag: Tag, body: String): String =
      s"<${tag.name}>\n" + body.replace(s"</${tag.name}>", s"</ ${tag.name}>") + s"\n</${tag.name}>"

    private[workflows] def review(snapshot: ReviewArticle.Snapshot, config: ReviewArticle.Settings): String =
      val cut = snapshot.truncated match
        case ReviewArticle.Snapshot.Truncated.Truncated =>
          s"\n(The body is cut at ${ReviewPanel.Count.number(config.articleChars)} characters.)"
        case ReviewArticle.Snapshot.Truncated.Whole => ""
      s"Review the article [[${snapshot.slug.shown}]] — \"${snapshot.title.shown}\", kind ${snapshot.kind.shown}.$cut\n\n" +
        data(Tag.Article, snapshot.body.shown) + generated(snapshot)

    private[workflows] def confirming(confirming: ReviewArticle.Confirming): String = confirming match
      case ReviewArticle.Confirming.Reviewing  => ""
      case ReviewArticle.Confirming.Confirming =>
        "\n\nThis is the run's FINAL pass: it confirms what the run fixed. Check your open findings and the text the run " +
          "changed; a MAJOR you raise for the first time that the run's edits did not cause is recorded for the next run, " +
          "not this one."

    private[workflows] def generated(snapshot: ReviewArticle.Snapshot): String =
      snapshot.coverage.fold("") { filtered =>
        val notUsed = filtered.notUsed
          .map(entry =>
            s"- [[${entry.source.citekey.shown}]]${entry.reason
                .fold(" — no reason given")(reason => s" — ${reason.shown}")}"
          )
          .mkString("\n")
        "\n\nAfter the body the page shows these sections, which CODE generates from the article's filter and its " +
          "stored reasons (the filter's sources it does not cite, each with its reason; the counts; the statuses; the " +
          "disagreement edges). Check the reasons against the records; the text itself is not the writer's.\n\n" +
          data(
            Tag.Generated,
            s"Filter: ${filtered.line.shown} → ${filtered.total.shown} sources\n\n## Not used\n\n$notUsed"
          )
      }

    private[workflows] def cited(snapshot: ReviewArticle.Snapshot): String =
      if snapshot.cited.isEmpty then ""
      else
        "\n\nThe sources the article cites, each with the status the database records for it (code read them):\n\n" +
          data(Tag.Cited, snapshot.cited.map(line).mkString("\n"))

    private def line(reference: ReviewArticle.Snapshot.Reference): String =
      s"- [[${reference.citekey.shown}]] — ${reference.title.fold("not in the corpus")(_.shown)}" +
        reference.year.fold("")(year => s" (${year.shown})") +
        reference.status.fold("")(status => s", ${status.toString.toLowerCase(Locale.ROOT)}")

    private[workflows] def reasons(snapshot: ReviewArticle.Snapshot, config: ReviewArticle.Settings): String =
      val reasoned = snapshot.critiques
        .filter(_.state == Critique.State.Reasoned)
        .take(ReviewPanel.Count.number(config.critiqueReasoned))
      if reasoned.isEmpty then ""
      else
        "\n\nCritiques the article sets aside with a stored reason (the generated Method note counts them; check a " +
          "reason against the records like a Not used reason):\n\n" +
          data(
            Tag.Reasons,
            reasoned
              .map(pair =>
                s"- ${pair.src.citekey.shown}>${pair.dst.citekey.shown}: ${pair.reason.fold("")(_.text.shown)}"
              )
              .mkString("\n")
          )

    private[workflows] def shownPairs(pairs: Vector[Critique], config: ReviewArticle.Settings): Vector[Critique] =
      Critique.bearing(pairs).take(ReviewPanel.Count.number(config.critiquePairs))

    private[workflows] def checklist(shown: Vector[Critique], confirming: ReviewArticle.Confirming): String =
      if shown.isEmpty then ""
      else
        val task = confirming match
          case ReviewArticle.Confirming.Confirming =>
            "This is the run's FINAL pass: it verifies. No ruling is owed; raise a missing-critique MAJOR only for a pair " +
              "the revision left open or broke, and only when the article states the criticised claim unqualified."
          case ReviewArticle.Confirming.Reviewing => "Rule on every open pair shown in full."
        "\n\nThe article's critique checklist, built by code from the typed edges (a pair is addressed when both sources " +
          s"are cited in one paragraph; reasoned when a reason is stored; else open). $task\n\n" +
          data(Tag.Checklist, shown.map(pair).mkString("\n"))

    private def pair(critique: Critique): String =
      s"- ${critique.src.citekey.shown}>${critique.dst.citekey.shown} " +
        s"(${critique.kinds.map(_.toString.toLowerCase(Locale.ROOT)).mkString(", ")}): " +
        s"[[${critique.criticised.citekey.shown}]] is criticised by [[${critique.critic.citekey.shown}]]"

    private[workflows] def ledger(
        ledger: Ledger,
        only: Option[Ledger.Reviewer],
        lookups: Lookups,
        config: ReviewArticle.Settings
    ): String =
      val text = ledgerText(ledger, only, config)
      val full = lookups match
        case Lookups.Lookups => "every check of your instructions, the database look-ups included"
        case Lookups.Text    => "every check of your instructions"
      if text.isEmpty then ""
      else
        "\n\nThis article has been reviewed before. Its review ledger follows: give a check for each OPEN finding " +
          "of yours, and do not raise again what it shows as closed unless the text has regressed. The ledger adds to " +
          s"your full review of the article — $full — and never replaces it.\n\n" + data(Tag.Ledger, text)

    private[workflows] def ledgerText(
        ledger: Ledger,
        only: Option[Ledger.Reviewer],
        config: ReviewArticle.Settings
    ): String =
      val mine = ledger.entries.filter(entry => only.forall(_ == entry.finding.reviewer))
      val open = mine.filter(_.status == Ledger.Status.Open).map(entry => findingText(entry.finding, None))
      val closed = mine
        .filterNot(_.status == Ledger.Status.Open)
        .takeRight(ReviewPanel.Count.number(config.ledgerClosedLines))
        .map(entry =>
          s"- ${entry.finding.id.shown} [${entry.finding.reviewer.wire.shown}] ${entry.status.wire.shown}: " +
            s"${entry.finding.issue.shown.take(160)}"
        )
      val lessons = ledger.lessons.map(lesson => s"- ${lesson.text.shown}")
      Vector(
        Option.when(open.nonEmpty)("Open findings:\n" + open.mkString("\n")),
        Option.when(closed.nonEmpty)("Closed findings:\n" + closed.mkString("\n")),
        Option.when(lessons.nonEmpty)("Lessons:\n" + lessons.mkString("\n"))
      ).flatten.mkString("\n\n")

    private[workflows] def findingText(finding: Ledger.Finding, note: Option[Ledger.Entry.Note]): String =
      val escalated = finding.escalated match
        case Ledger.Escalated.Escalated => " [raised again after a rejection]"
        case Ledger.Escalated.Regular   => ""
      s"- ${finding.id.shown} [${finding.reviewer.wire.shown}, ${finding.severity.wire.shown}, ${finding.kind.shown}]$escalated " +
        s"where: ${finding.where.shown}\n  quote: ${finding.quote.shown}\n  problem: ${finding.issue.shown}\n  fix: ${finding.fix.shown}" +
        finding.pair.fold("")(pair => s"\n  pair: ${pair.src.shown}>${pair.dst.shown}") +
        finding.evidence
          .map(evidence =>
            s"\n  evidence: [[${evidence.citekey.shown}]]${evidence.offset.fold("")(offset => s" @${offset.shown}")}: " +
              s"\"${evidence.quote.shown.replace("\n", " ").take(400)}\""
          )
          .mkString +
        note.fold("")(said => s"\n  note: ${said.shown}")

    private[workflows] def recheck(
        snapshot: ReviewArticle.Snapshot,
        reviewer: Ledger.Reviewer,
        ledger: Ledger,
        asked: Vector[Ledger.Entry],
        edited: ReviewArticle.Edited,
        config: ReviewArticle.Settings
    ): String =
      val ids = asked.map(_.finding.id.shown).mkString(", ")
      val notes = ledger.notes
      val toCheck = asked.map(entry => findingText(entry.finding, notes.get(entry.finding.id))).mkString("\n")
      val rest = ledgerText(
        Ledger(
          ledger.slug,
          ledger.entries.filterNot(entry => asked.exists(_.finding.id == entry.finding.id)),
          ledger.lessons,
          ledger.task
        ),
        Some(reviewer),
        config
      )
      val passages =
        if edited.passages.isEmpty && edited.removed.isEmpty then "(no passage changed)"
        else
          (edited.passages.map(passage =>
            passage.heading.fold("")(heading => s"### ${heading.shown}\n") + passage.text.shown
          ) ++ edited.removed.map(paragraph => s"(removed) ${paragraph.shown}")).mkString("\n\n")
      s"VERIFICATION PASS on the article [[${snapshot.slug.shown}]] — \"${snapshot.title.shown}\", kind ${snapshot.kind.shown}. " +
        s"The fixer revised it and claims to have fixed these findings of yours: $ids. Give one check per finding against " +
        "the CURRENT article, then look for regressions in the edited passages only (outside them, report only a factual " +
        "error, with evidence).\n\n" + data(Tag.ToCheck, toCheck) + "\n\n" + data(Tag.Edited, passages) +
        (if rest.isEmpty then "" else "\n\n" + data(Tag.Ledger, rest)) + "\n\n" + data(
          Tag.Article,
          snapshot.body.shown
        ) +
        (if reviewer == Ledger.Reviewer.ColdReader then "" else generated(snapshot) + cited(snapshot))

  private object Numbers extends Newtype[Int, Pure]:
    private[ReviewPanelist] def of(number: Int): T = carry(number)
    private[ReviewPanelist] def read(iteration: ToolLoop.Iteration): Int = unwrap(lift.carried(iteration))
