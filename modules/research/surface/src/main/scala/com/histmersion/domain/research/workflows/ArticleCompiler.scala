package com.histmersion
package domain.research.workflows

import api.research.workflows.CompileAnswer
import domain.automation.agents.{AgentDefinition, AgentRole, RunOptions, RunProgram, RunService, RunSteps, StepState}
import domain.automation.agents.generation.{Canonical, Definition, ToolStyle}
import domain.automation.models.{Answer, Message, ToolLoop}
import domain.kernel.principal.Principal
import domain.kernel.problem.Problems
import domain.library.Citekey
import domain.library.sources.{Source, SourceService}
import domain.research.articles.{Article, Draft, DraftService}
import kernel.Newtype
import kernel.boundary.text.Show.shown
import operations.grant.{Authorizer, Grant}
import util.nonempty.NonEmptyVector
import util.runtime.Live

import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.Transformer
import io.scalaland.chimney.dsl.*

final class ArticleCompiler(
    canonical: Canonical.Source,
    answers: ArticleCompiler.Answers,
    codecs: CompileArticle.Codecs,
    settings: Live[CompileArticle.Settings],
    selection: FilterInferrer.Selection,
    options: RunOptions.Reader,
    site: ArticleCompiler.Site
) extends CompileArticle.Writer:
  import ArticleCompiler.*

  def extract(
      record: RunService.Record,
      snapshot: CompileArticle.Snapshot,
      found: CompileArticle.Found,
      citekey: Citekey,
      index: CompileEvidence.Index,
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, CompileEvidence.Extracted] =
    val config = settings.current
    val text = site.record(record, citekey, config.recordChars)
    val limits = CompileEvidence.Limits(config.maxClaims, config.minRatio)
    for
      model <- selection.forRun(record, AgentRole.Extractor)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      found0 <- definition(current, AgentDefinition.CompileExtractor)
      system <- current.system(found0, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      extracted <- models.checked(
        AgentDefinition.CompileExtractor,
        CompileArticle.Step.extract(index),
        model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = Words.message(Words.extraction(snapshot, found, citekey, text)),
          tools = Vector.empty,
          answer = answers.extract,
          maxIterations = ToolLoop.Iteration.lift.carried(found0.maxTurns),
          maxTokens = config.steps.maxTokens
        ),
        raw = answers.extractRaw,
        codec = codecs.extracted,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.CompileExtractor.tools
      )((said, round) => CompileEvidence.checked(Words.extracted(said), citekey, text, limits, round))
    yield extracted

  def draft(
      record: RunService.Record,
      snapshot: CompileArticle.Snapshot,
      found: CompileArticle.Found,
      evidence: CompileEvidence.Evidence,
      extracted: Vector[CompileEvidence.Extracted],
      models: RunProgram.Models^
  ): Either[RunSteps.Halt, CompileDraft.Drafted] =
    val config = settings.current
    val notes = options.read(record.row.params).fold(_ => Vector.empty, _.notes)
    val asked = CompileDraft.Asked(
      slug = snapshot.slug,
      mode = snapshot.mode,
      title = Option
        .when(snapshot.mode == CompileDraft.Mode.Extend)(snapshot.title)
        .orElse(
          options.read(record.row.params).toOption.flatMap(_.title).map(Words.title)
        ),
      kind = snapshot.kind,
      current = snapshot.body,
      evidence = evidence,
      reasonChars = config.reasonChars
    )
    for
      model <- selection.forRun(record, AgentRole.Writer)
      current <- canonical.read.left.map(RunSteps.Halt.Fail(_))
      found0 <- definition(current, AgentDefinition.CompileWriter)
      system <- current.system(found0, ToolStyle.Bare).left.map(RunSteps.Halt.Fail(_))
      drafted <- models.checked(
        AgentDefinition.CompileWriter,
        CompileArticle.Step.draft,
        model,
        ToolLoop.Step(
          system = ToolLoop.System.lift.carried(system),
          prompt = Words.message(Words.drafting(snapshot, found, evidence, extracted, notes)),
          tools = Vector.empty,
          answer = answers.draft,
          maxIterations = ToolLoop.Iteration.lift.carried(found0.maxTurns),
          maxTokens = config.draftMaxTokens
        ),
        raw = answers.draftRaw,
        codec = codecs.drafted,
        retries = StepState.MaxRetries.lift.carried(config.steps.retries),
        limit = config.limit,
        allowed = AgentDefinition.CompileWriter.tools
      ) { (said, round) =>
        val answer = Words.drafted(said)
        CompileDraft.checked(answer, asked, site.corpus(record, snapshot, answer), round)
      }
    yield drafted

  private def definition(current: Canonical, agent: AgentDefinition[?]): Either[RunSteps.Halt, Definition] =
    current.definitions
      .find(_.name == agent.name)
      .toRight(
        RunSteps.Halt.Fail(
          NonEmptyVector.one(Definition.Refused(ReviewPanelist.Words.file(agent), Definition.Flaw.Unreadable))
        )
      )

object ArticleCompiler:
  final case class Answers(
      extract: Answer[CompileAnswer.Extract],
      extractRaw: RunSteps.Codec[CompileAnswer.Extract],
      draft: Answer[CompileAnswer.Draft],
      draftRaw: RunSteps.Codec[CompileAnswer.Draft]
  )

  final class Site(sources: SourceService, drafts: DraftService, authorizer: Authorizer):
    def record(record: RunService.Record, citekey: Citekey, chars: CompileEvidence.Count): CompileEvidence.Text =
      reading(record) {
        for
          source <- sources.get(citekey)
          findings <- sources.findings(source.citekey)
          scan <- sources.scan(source.citekey)
        yield Words.record(source, findings.map(_.claim.shown), scan.map(_.shown), chars)
      }.getOrElse(Words.empty)

    def corpus(
        record: RunService.Record,
        snapshot: CompileArticle.Snapshot,
        answer: CompileDraft.Answer
    ): Option[CompileDraft.Corpus] =
      CompileDraft.combined(snapshot.mode, snapshot.body, answer).toOption.flatMap { body =>
        reading(record) {
          val names = body.targets.flatMap(_.citekey).toSet
          for
            checked <- drafts.checked(snapshot.slug, Draft.Whole(body), Some(snapshot.kind))
            linked <- sources.linked(names)
            known <- sources.known(linked.keySet, Set.empty)
          yield CompileDraft.Corpus(
            checked = checked,
            known = linked.keySet,
            statuses = known.sources.map(source => source.citekey -> source.status).toMap
          )
        }.toOption
      }

    private def reading[A](record: RunService.Record)(work: => Either[Problems, A]): Either[Problems, A] =
      authorizer.lend(Grant.ResearchRead, record.row.starter.getOrElse(Principal.Anonymous))(work).flatten

  given evidenceText: Transformer[CompileAnswer.Text, CompileEvidence.Text] = CompileEvidence.Text.lift.carried(_)
  given draftText: Transformer[CompileAnswer.Text, CompileDraft.Text] = CompileDraft.Text.lift.carried(_)

  private object Flags extends Newtype[Boolean, Pure]:
    private[ArticleCompiler] def relevant(flag: CompileAnswer.Relevant): CompileEvidence.Relevant =
      if unwrap(lift.carried(flag)) then CompileEvidence.Relevant.Relevant else CompileEvidence.Relevant.Irrelevant

  private[workflows] object Words extends Newtype[String, Pure]:
    private def raw[A, C](value: A)(using Newtype.Lift[A, String, C]): String = unwrap(lift.carried(value))

    private[workflows] def message(text: String): Message.Text = Message.Text.lift.carried(carry(text))
    private[workflows] def empty: CompileEvidence.Text = CompileEvidence.Text.lift.carried(carry(""))
    private[workflows] def title(text: RunOptions.Text): Article.Title = Article.Title.lift.carried(text)

    private[workflows] def extracted(said: CompileAnswer.Extract): CompileEvidence.Answer =
      CompileEvidence.Answer(
        relevant = Flags.relevant(said.relevant),
        reason = said.reason.transformInto[CompileEvidence.Text],
        claims = Option(said.claims).getOrElse(Vector.empty).map(_.transformInto[CompileEvidence.ClaimAnswer])
      )

    private[workflows] def drafted(said: CompileAnswer.Draft): CompileDraft.Answer =
      CompileDraft.Answer(
        title = said.title.transformInto[CompileDraft.Text],
        summary = said.summary.transformInto[CompileDraft.Text],
        body = said.body.transformInto[CompileDraft.Text],
        section = said.section.map(_.transformInto[CompileDraft.Text]),
        reasons = Option(said.reasons).getOrElse(Vector.empty).map(_.transformInto[CompileDraft.ReasonAnswer])
      )

    private[workflows] def record(
        source: Source,
        findings: Vector[String],
        scan: Option[String],
        chars: CompileEvidence.Count
    ): CompileEvidence.Text =
      val parts = Vector(
        source.summary.map(summary => s"Summary:\n${summary.shown}"),
        Option.when(findings.nonEmpty)("Findings:\n" + findings.map(finding => s"- $finding").mkString("\n")),
        source.notes.map(notes => s"Notes:\n${notes.shown}"),
        scan.map(text => s"Text:\n$text")
      ).flatten
      CompileEvidence.Text.lift.carried(
        carry(parts.mkString("\n\n").take(CompileEvidence.Count.number(chars).max(0)))
      )

    private def data(tag: String, body: String): String =
      s"<$tag>\n" + body.replace(s"</$tag>", s"</ $tag>") + s"\n</$tag>"

    private[workflows] def extraction(
        snapshot: CompileArticle.Snapshot,
        found: CompileArticle.Found,
        citekey: Citekey,
        record: CompileEvidence.Text
    ): String =
      val fact = found.sources.find(_.citekey == citekey)
      s"The article: \"${snapshot.title.shown}\" (${snapshot.kind.shown}) — its question is what the sources say about it.\n" +
        s"The source: [[${citekey.shown}]] — ${fact.fold("")(_.title.shown)} (${fact.flatMap(_.year).fold("n.d.")(_.shown)}), " +
        s"status ${fact.fold("unknown")(fact => CompileDraft.statusWord(fact.status).shown)}.\n\n${data(tag = "source-record", body = raw(record))}"

    private[workflows] def drafting(
        snapshot: CompileArticle.Snapshot,
        found: CompileArticle.Found,
        evidence: CompileEvidence.Evidence,
        extracted: Vector[CompileEvidence.Extracted],
        notes: Vector[RunOptions.Text]
    ): String =
      val task = snapshot.mode match
        case CompileDraft.Mode.Create =>
          s"Write a NEW ${snapshot.kind.shown} article titled \"${snapshot.title.shown}\" (slug ${snapshot.slug.shown}) from the claim table below."
        case CompileDraft.Mode.Extend =>
          s"EXTEND the ${snapshot.kind.shown} article \"${snapshot.title.shown}\" (slug ${snapshot.slug.shown}): write only what the new sources in the " +
            "claim table add, and say under which existing heading it goes. The current article:\n\n" +
            data(tag = "article", body = snapshot.body.shown)
      val noted =
        if notes.isEmpty then ""
        else "\n\nNotes from the person who started this run:\n" + notes.map(note => s"- ${raw(note)}").mkString("\n")
      s"$task\n\n${data(tag = "evidence", body = table(evidence, extracted))}\n\n" +
        s"The article is compiled from ${found.filter.shown} → ${found.total.shown}. Code records this filter with the article and " +
        "generates its Not used list and Method note from it; give a reason for each source of the claim table you do " +
        "not cite in `reasons`." + noted

    private[workflows] def table(
        evidence: CompileEvidence.Evidence,
        extracted: Vector[CompileEvidence.Extracted]
    ): String =
      val sources = evidence.sources
        .filter(source => evidence.used.contains(source.citekey))
        .map { source =>
          val claims = extracted.find(_.citekey == source.citekey).toVector.flatMap(_.claims).map { claim =>
            val when = claim.date.fold("")(date => s" · date: ${raw(date)}")
            val where = claim.place.fold("")(place => s" · place: ${raw(place)}")
            s"  - ${raw(claim.claim)} (confidence ${CompileDraft.confidenceWord(claim.confidence).shown}$when$where)\n" +
              s"    quote: \"${raw(claim.quote)}\""
          }
          val status = CompileDraft.statusWord(source.status).shown
          s"- [[${source.citekey.shown}]] — ${source.title.shown} (${source.year.fold("n.d.")(_.shown)}), " +
            s"status **$status**\n" + claims.mkString("\n")
        }
      val edges =
        if evidence.edges.isEmpty then "none recorded among these sources (not evidence of agreement)"
        else
          evidence.edges
            .map(edge => s"[[${edge.from.shown}]] ${CompileDraft.edgeWord(edge.kind).shown} [[${edge.to.shown}]]")
            .mkString("; ")
      val checklist =
        if evidence.edges.isEmpty then ""
        else
          "- the critique checklist: each edge is answered when its two sources are cited in ONE paragraph — the one that " +
            "states the criticised claim (the target of challenges/refutes/updates; the older work of superseded_by), with the " +
            "critique in a sentence from the critic's claims. A paragraph that names an author cites that author's work there.\n"
      val weight = evidence.weights
        .filter(weight => CompileEvidence.Count.number(weight.claims) > 0)
        .sortBy(weight => -CompileEvidence.Count.number(weight.claims))
        .map(weight => s"[[${weight.citekey.shown}]] ${weight.claims.shown}")
        .mkString(", ")
      val unused =
        if evidence.notUsed.isEmpty then "none"
        else evidence.notUsed.map(omitted => s"[[${omitted.citekey.shown}]]: ${omitted.reason.shown}").mkString("\n- ")
      val disputed =
        if evidence.disputed.isEmpty then "none"
        else evidence.disputed.map(citekey => s"[[${citekey.shown}]]").mkString(", ")
      s"Filter: ${evidence.filter.shown} → ${evidence.total.shown}\n\n## Claim table\n\n${sources.mkString("\n")}\n\n" +
        s"## Evidence model\n\n- disagreement edges among the sources: $edges\n$checklist" +
        s"- sources with a non-current status: $disputed\n" +
        s"- claims per source (due weight): $weight\n\n## Not used\n\n- $unused"
