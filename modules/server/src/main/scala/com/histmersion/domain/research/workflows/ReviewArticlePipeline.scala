package com.histmersion
package domain.research.workflows

import com.histmersion.domain.research.workflows.Ledger
import com.histmersion.domain.research.workflows.Merged
import com.histmersion.domain.research.workflows.Snapshot
import com.histmersion.domain.research.workflows.Finding
import com.histmersion.domain.research.workflows.Reviewer
import com.histmersion.domain.research.workflows.Amended
import com.histmersion.domain.research.workflows.Report
import com.histmersion.domain.research.workflows.Closure
import com.histmersion.domain.research.workflows.Recheck
import com.histmersion.domain.research.workflows.Check
import com.histmersion.domain.research.workflows.OpenStyle
import com.histmersion.domain.research.workflows.BodyCorpus
import com.histmersion.domain.research.workflows.Severity
import com.histmersion.domain.research.workflows.CritiqueRule
import com.histmersion.domain.research.workflows.Prior
import com.histmersion.domain.research.workflows.RulesAnswer
import com.histmersion.domain.research.workflows.ColdReaderAnswer
import com.histmersion.domain.research.workflows.SkepticAnswer
import com.histmersion.domain.research.workflows.SpotRule
import com.histmersion.domain.research.workflows.Edited
import com.histmersion.domain.research.workflows.RecheckAnswer
import com.histmersion.domain.research.workflows.Entry
import com.histmersion.domain.research.workflows.FixGuards
import com.histmersion.domain.research.workflows.FixerAnswer
import com.histmersion.api.automation.queue.QueuePatch
import com.histmersion.api.automation.queue.QueueItem
import com.histmersion.api.json.NewtypeCodecs.given
import com.histmersion.util.json.RawJson
import com.histmersion.util.json.RawJson.*
import hearth.kindlings.jsoniterjson.Json
import com.histmersion.util.problem.{Problem, Problems}
import com.histmersion.util.problem.Text.{sentence, sentences}

import hearth.kindlings.optics.syntax.*

import com.histmersion.domain.library.workflows.{AgentUpstream, SourceProposals}

import com.histmersion.domain.automation.agents.{
  AgentDefinitions,
  AgentRepo,
  AnswerSchemas,
  Checked,
  Halt,
  Prompt,
  RunCtx,
  StepAgent,
  Writes
}
import com.histmersion.domain.automation.workflows.PipelineDef

import com.histmersion.domain.automation.worklists.{QueueItemId, QueueScope, WorkListControllers}

import com.histmersion.api.{Api, Write}
import com.histmersion.config.*
import com.histmersion.domain.*
import com.histmersion.api.automation.Agents.{Pipeline, Role}
import com.histmersion.domain.ReviewArticle.*
import com.histmersion.api.automation.Queue
import com.histmersion.domain.research.{CritiquePair, CritiquePairing, CritiqueReason, CritiqueRef, CritiqueState}
import com.histmersion.domain.research.workflows.ResearchTransformers.{articleOut, critiqueReasonOut}
import io.scalaland.chimney.dsl.*
import com.histmersion.api.research.Article
import com.histmersion.domain.research.Slug
import com.histmersion.domain.library.Citekey
import com.histmersion.domain.research.articles.ArticlesControllers
import com.histmersion.domain.automation.Run
import com.histmersion.domain.Title
import com.histmersion.api.text.WikiLinks
import com.histmersion.domain.library.sources.SourcesControllers
import com.histmersion.util.database.WritePermit
import com.histmersion.domain.Creator
import com.histmersion.lint.{tolerated, LintRule}
import com.histmersion.domain.Plural

/** `review-article <slug> [fix] [rounds]` (docs/research-embedded-agents.md §4.3, docs/research-review-convergence.md
  * §6): the adversarial review panel of the `review-article` skill, run by the server, around the article's REVIEW
  * LEDGER ([[ReviewLedger]]) — every finding ever raised on it, with what became of it, and the lessons learned. The
  * run loads it first (`ledger`), and every pass reads and extends it.
  *
  * Pass 1 is a FULL panel: `snapshot-1` (the body and its update token, held by the engine; with the article's coverage
  * when it records a filter, #958) · `mechanical-1` (what code can check with certainty, as `M` findings — the coverage
  * drift among them) · `rules-1`, `cold-reader-1`, `skeptic-1` IN PARALLEL, each given the ledger and answering a check
  * for each open finding of its own · `ledger-1` (the pass absorbed: checks applied, findings matched to the ledger's
  * or added under new ids, written) · `merge-1` (the open findings: the fixer's input and the pass's verdict) ·
  * `proposals-1` (the skeptic's database corrections, through [[Approvals]]).
  *
  * While a MAJOR is open, fixing was asked for and passes remain: `fixer-r` (edits anchored on the body's own text,
  * applied by code and the result verified — [[ReviewArticle.checkBody]], the same check its `check_edits` tool runs —
  * every major decided, every rejection quoted from the record) · `patch-r` (with the snapshot's `ifUpdatedAt`; a 412
  * drops the fix and the next pass is a full one on the other writer's text). Then a TARGETED pass r+1: `snapshot-r` ·
  * `mechanical-r` (the lint again, plus the formatting errors the edits introduced) · `rules-check-r`,
  * `cold-reader-check-r`, `skeptic-check-r` in parallel — only the reviewers that own a finding the fixer claims to
  * have fixed, each verifying those findings against the edited passages and looking for regressions there (a new MAJOR
  * outside them only as a factual error with evidence) · `ledger-r` · `merge-r`.
  *
  * When the passes end and the fixer ran, a final FULL panel confirms the result (numbered as the next pass) — by
  * default only when no MAJOR is left open (`agents.review.final-panel`). Then `record`: the log line, the article's
  * ONE backlog item listing its open MAJORs (created, rewritten or closed, #934), and the ledger.
  *
  * The CRITIQUE CHECKLIST (docs/research-review-convergence.md §6.8) rides on every snapshot: the full pass's skeptic
  * rules on its open pairs (a missing-critique MAJOR naming one, or not material — a reason code stores at `ledger-r`),
  * a missing-critique MAJOR is held to an open pair per pass, and the fixer may set one aside with a reason its patch
  * stores.
  *
  * Tools: the rules reviewer and the skeptic read the database (the skeptic also the citation graph forward); the cold
  * reader gets NOTHING but the article; the fixer reads, dry-runs its edits, and writes only through code. A reviewer's
  * finding carries the records it rests on (citekey, offset, quote — checked against the record by code), and the fixer
  * reads them under the finding.
  *
  * Writes (the patch, the ledger, the proposals, the log and tasks lines) go through the run's gate. A DRY run records
  * them on their steps, carries the ledger in memory, and hands the fixer's unwritten revision to the next pass IN
  * MEMORY, so a `fix` dry run exercises every pass a real one would.
  */
@tolerated(LintRule.Layer, "pending G7 (separate types per layer)")
@tolerated(LintRule.Repository, "pending G11 (a repository stays inside its feature)")
final class ReviewArticlePipeline(
    site: ResearchSite,
    ledgers: => ReviewLedgerService,
    cfg: => ResearchAgentsConfig,
    lib: => LibraryAgentsConfig,
    approvals: SourceProposals,
    definitions: AgentDefinitions,
    stepRecords: ResearchRecords
) extends PipelineDef:
  import stepRecords.given
  val pipeline: Pipeline = Pipeline.ReviewArticle

  /** The running totals; `fixed` = the fixer has run at least once; `reasons` = the critique reasons this run stored (a
    * dry run's snapshots count them, since it never wrote them).
    */
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final private case class Carry(
      ledger: Ledger,
      applied: Int,
      rejectedCount: Int,
      fixed: Boolean,
      reasons: List[CritiqueReason] = Nil
  )

  /** Where a pass leaves the run: its merged result (the open findings), the snapshot it reviewed, the totals, a dry
    * run's unwritten body (what the next snapshot reads instead of the stored one), and whether it was a targeted pass
    * (what a confirming full panel would confirm).
    */
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final private case class State(
      merged: Merged,
      snap: Snapshot,
      carry: Carry,
      unwritten: Option[domain.research.workflows.Fix.Body],
      targeted: Boolean = false
  )

  /** The last pass: its number, whether it was the confirming full panel, and the MAJORs that panel found new and
    * deferred to the next run (§6.9).
    */
  @tolerated(LintRule.BooleanParam, "pending ADR 0027 (a state is an enum, not a Boolean)")
  final private case class End(state: State, round: Int, confirmed: Boolean, deferred: List[Finding.Id] = Nil)

  private val Reviewers = List(Reviewer.Rules, Reviewer.ColdReader, Reviewer.Skeptic)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  def run(ctx: RunCtx)(using WritePermit)(using Creator.New): Either[Halt, PipelineDef.Summary] =
    Slug.parse(ctx.run.target.value).left.map(p => Halt.Fail(p)).flatMap(runFor(ctx, _))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def runFor(ctx: RunCtx, slug: Slug)(using WritePermit)(using Creator.New): Either[Halt, PipelineDef.Summary] =
    val fix = ctx.run.params.fixes
    val rounds = ReviewArticle.rounds(
      ctx.run.params.rounds.map(r => RequestedRounds(r.value)),
      DefaultRounds(cfg.review.maxRounds.value),
      RoundCap(cfg.review.roundsCap.value),
      FixRun(fix)
    )
    for
      ledger <- ctx.code[Ledger](AgentRepo.StepRecord.Name("ledger"))(load(slug))
      first <- full(ctx, slug, 1, Carry(ledger, 0, 0, fixed = false), None, fixable = fix)
      end <- loop(ctx, slug, 1, rounds, fix, first, first.snap)
      line <- ctx.code[String](AgentRepo.StepRecord.Name("record"))(record(ctx, slug, end))
    yield PipelineDef.Summary(line)

  private def runId(ctx: RunCtx): Run.Id = ctx.runId

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def minRatio: AgentVerify.MinRatio = AgentVerify.MinRatio(lib.verify.quoteMinRatio.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def domainBody(b: domain.research.workflows.Fix.Body): domain.research.Article.Body =
    domain.research.Article.Body(b.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def apiBody(b: domain.research.workflows.Fix.Body): Article.Body = Article.Body(b.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def checked[O](r: Either[List[Problem], (O, List[String])]): Either[List[Problem], Checked[O]] =
    r.map((o, ws) => Checked(o, ws.map(Checked.Warnings(_))))

  /** After pass `r`: fix and verify while a MAJOR is open and passes remain, then (maybe) confirm. `start`: the run's
    * first snapshot — what the confirming panel's regressions are measured from.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def loop(
      ctx: RunCtx,
      slug: Slug,
      r: Int,
      rounds: ReviewArticle.RoundCount,
      fix: Boolean,
      st: State,
      start: Snapshot
  )(using WritePermit)(using Creator.New): Either[Halt, End] =
    if st.merged.done(Merged.Round(r), rounds, FixRun(fix)) then finish(ctx, slug, r, st, start)
    else if st.snap.truncated.value then
      ctx.warn(
        s"round $r: the article is longer than agents.review.article-chars; it was reviewed cut and is not revised"
      )
      finish(ctx, slug, r, st, start)
    else
      val c = st.carry
      for
        fixed <- fixer(ctx, st.snap, st.merged, c.ledger, r, c.reasons)
        after = c.ledger.applyFix(fixed, runId(ctx), ReviewLedger.ApplyFixRound(r))
        patched <- ctx.code[Amended](AgentRepo.StepRecord.Name(s"patch-$r"))(
          ctx.byAnswer(fixerStep(r))(write(ctx, st.snap, fixed, r, after))
        )
        carry = Carry(
          if patched.conflict.value then c.ledger else after,
          c.applied + fixed.applied.size,
          c.rejectedCount + fixed.rejected.size,
          fixed = true,
          if patched.conflict.value then c.reasons else c.reasons ++ setAsideReasons(ctx, fixed)
        )
        unwritten = if patched.conflict.value then None else Option.when(ctx.dryRun)(fixed.body)
        next <-
          if patched.conflict.value then full(ctx, slug, r + 1, carry, None, fixable = r + 1 < rounds.value)
          else targeted(ctx, slug, r + 1, st.snap, carry, unwritten)
        end <- loop(ctx, slug, r + 1, rounds, fix, next, if patched.conflict.value then next.snap else start)
      yield end

  /** The passes are over: a run whose last pass verified a fix ends with a full panel when `agents.review.final-panel`
    * asks for one (by default: only when no MAJOR is open). A run whose last pass was a full one (no fix, or a fix lost
    * to a concurrent writer) has nothing to confirm.
    */
  private def finish(ctx: RunCtx, slug: Slug, r: Int, st: State, start: Snapshot)(using
      WritePermit
  )(using Creator.New): Either[Halt, End] =
    val confirm = st.targeted && (cfg.review.finalPanelMode match
      case FinalPanel.Always => true
      case FinalPanel.Clear  => st.merged.majors.isEmpty
      case FinalPanel.Never  => false)
    if !confirm then Right(End(st, r, confirmed = false))
    else
      full(ctx, slug, r + 1, st.carry, st.unwritten, fixable = false, confirming = Some(start))
        .map(f => End(f, r + 1, confirmed = true, f.merged.deferred))

  /** A full panel: every reviewer over the whole article, with the ledger. `fixable`: the fixer still works in this run
    * after it (pass 1 of a fixing run). `confirming`: this is the run's confirming panel, and the run's first snapshot
    * — the final pass VERIFIES (§6.9): it owes no rulings on the checklist, and a MAJOR it finds new that is no
    * regression of the run is deferred to the next run. The skeptic's not-material rulings are stored as critique
    * reasons with the ledger.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def full(
      ctx: RunCtx,
      slug: Slug,
      r: Int,
      carry: Carry,
      unwritten: Option[domain.research.workflows.Fix.Body],
      fixable: Boolean,
      confirming: Option[Snapshot] = None
  )(using WritePermit)(using Creator.New): Either[Halt, State] =
    for
      snap <- ctx.code[Snapshot](AgentRepo.StepRecord.Name(s"snapshot-$r"))(
        snapshot(ctx, slug, unwritten, carry.reasons)
      )
      mech <- ctx.code[List[Finding]](AgentRepo.StepRecord.Name(s"mechanical-$r"))(
        Right(mechanicalOf(ctx, snap, r, None))
      )
      reports <- panel(ctx, snap, r, carry.ledger, fixable, confirming.isDefined)
      stored = notMaterial(ctx, reports)
      ledger <- ctx.code[Ledger](AgentRepo.StepRecord.Name(s"ledger-$r")) {
        storeReasons(ctx, slug, stored)
        val absorbed = absorbFull(ctx, carry.ledger, r, mech, reports, snap)
        val led = confirming.fold(absorbed) { start =>
          val edited = ReviewLedger.editedPassages(start.body, snap.body).text
          val (d, ids) = carry.ledger.deferFinal(
            absorbed,
            runId(ctx),
            f => f.finalRegression(start.critiques, snap.critiques, edited, minRatio)
          )
          if ids.nonEmpty then
            ctx.warn(
              s"round $r (the final pass): ${Plural.Noun("new MAJOR").counted(ids.size.toLong)} deferred to the next run — " +
                ids.mkString(", ") + " (logged in the ledger and the backlog item; not this run's verdict)"
            )
          d
        }
        Right(persist(ctx, led))
      }
      cold = reports.find(_.reviewer == Reviewer.ColdReader)
      merged <- ctx.code[Merged](AgentRepo.StepRecord.Name(s"merge-$r"))(
        Right(
          ledger.merged(
            Merged.Round(r),
            cold.flatMap(_.explainBack),
            cold.toList.flatMap(_.emptySlots),
            reports.flatMap(_.proposals).distinct,
            Some(runId(ctx))
          )
        )
      )
      _ <- ctx.code[List[String]](AgentRepo.StepRecord.Name(s"proposals-$r"))(Right(propose(ctx, merged)))
    yield State(
      merged,
      snap,
      carry.modify(_.ledger).setTo(ledger).modify(_.reasons).setTo(carry.reasons ++ stored),
      unwritten
    )

  /** A verification pass after a fix: the lint again, then each reviewer that owns a finding the fixer claims to have
    * fixed re-checks those, and the edited passages, only.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def targeted(
      ctx: RunCtx,
      slug: Slug,
      r: Int,
      prev: Snapshot,
      carry: Carry,
      unwritten: Option[domain.research.workflows.Fix.Body]
  )(using WritePermit)(using Creator.New): Either[Halt, State] =
    for
      snap <- ctx.code[Snapshot](AgentRepo.StepRecord.Name(s"snapshot-$r"))(
        snapshot(ctx, slug, unwritten, carry.reasons)
      )
      mech <- ctx.code[List[Finding]](AgentRepo.StepRecord.Name(s"mechanical-$r"))(
        Right(mechanicalOf(ctx, snap, r, Some(prev.body)))
      )
      edited = ReviewLedger.editedPassages(prev.body, snap.body)
      checks <- recheck(ctx, snap, r, carry.ledger, edited)
      ledger <- ctx.code[Ledger](AgentRepo.StepRecord.Name(s"ledger-$r"))(
        Right(persist(ctx, absorbTargeted(ctx, carry.ledger, r, mech, checks, snap)))
      )
      merged <- ctx.code[Merged](AgentRepo.StepRecord.Name(s"merge-$r"))(
        Right(ledger.merged(Merged.Round(r), run = Some(runId(ctx))))
      )
    yield State(merged, snap, carry.modify(_.ledger).setTo(ledger), unwritten, targeted = true)

  // ── the ledger ─────────────────────────────────────────────────────────────────────────────────

  private def load(slug: Slug): Either[Problems, Ledger] =
    ledgers.get(slug).map(_.getOrElse(Ledger(slug)))

  /** Write the ledger through the run's gate (a dry run keeps it in memory only). */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def persist(ctx: RunCtx, l: Ledger)(using WritePermit)(using Creator.New): Ledger =
    ctx.write(
      s"review ledger of [[${l.slug}]]: ${l.open.size} open (${l.openMajors.size} major), " +
        s"${l.entries.size - l.open.size} closed, ${l.lessons.size} lesson(s)",
      RawJson.parse(stepRecords.ledger.write(l).text).getOrElse(Json.Null)
    )(ledgers.put(l))(())
    l

  /** A full pass into the ledger: the mechanical findings re-checked by code, each reviewer's checks of its open
    * findings (a "fixed" missing critique whose pair is still open recorded not fixed, §6.9), then the pass's findings
    * — one per critique pair, deduplicated across reviewers by [[merge]] — matched to the ledger or added.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def absorbFull(
      ctx: RunCtx,
      l: Ledger,
      r: Int,
      mech: List[Finding],
      reports: List[Report],
      s: Snapshot
  )(using WritePermit): Ledger =
    val run = runId(ctx)
    val pass = merge(Merged.Round(r), mech, reports, Nil)
    val (m, _) = l.recheckMechanical(
      pass.findings.filter(_.reviewer == Reviewer.Mechanical),
      run,
      ReviewLedger.RecheckMechanicalRound(r)
    )
    val checkedLedger = reports.foldLeft(m)((led, rep) =>
      led.applyChecks(rep.reviewer, held(ctx, l, rep.checks, s), run, ReviewLedger.ApplyChecksRound(r))
    )
    val counted = reports
      .find(_.reviewer == Reviewer.ColdReader)
      .fold(checkedLedger)(c => checkedLedger.recheckTermCount(c.findings, run, ReviewLedger.RecheckTermCountRound(r)))
    val skeptics = l.open.filter(_.reviewer == Reviewer.Skeptic).flatMap(_.finding.pair)
    val (fs, dropped) = onePerPair(pass.findings.filterNot(_.reviewer == Reviewer.Mechanical), skeptics)
    dropped.foreach(ctx.warn)
    counted.absorb(fs, run, Closure.Round(r))._1

  @tolerated(LintRule.Copy, "pending G19 (lenses instead of .copy)")
  private def absorbTargeted(
      ctx: RunCtx,
      l: Ledger,
      r: Int,
      mech: List[Finding],
      checks: List[Recheck],
      s: Snapshot
  )(using WritePermit): Ledger =
    val run = runId(ctx)
    val (m, _) = l.recheckMechanical(mech, run, ReviewLedger.RecheckMechanicalRound(r))
    checks.foldLeft(m)((led, rc) =>
      led.applyRecheck(rc.copy(checks = held(ctx, l, rc.checks, s)), run, ReviewLedger.ApplyRecheckRound(r))
    )

  /** The checks of a pass, held to the checklist of the body it reviewed ([[holdPairChecks]]). */
  private def held(ctx: RunCtx, l: Ledger, cs: List[Check], s: Snapshot)(using WritePermit): List[Check] =
    val (out, ws) = holdPairChecks(cs, l.entries.map(_.finding), s.critiques)
    ws.foreach(ctx.warn)
    out

  /** The ledger as a reviewer of a full pass reads it, after the article (empty when it has none). `lookups`: the
    * reviewer reads the database — told the ledger does not replace that (a sonnet rules reviewer given a ledger
    * answered from it alone, with no tool call, #1840); the cold reader is not.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def ledgerText(l: Ledger, lookups: Boolean, only: Option[Reviewer] = None): String =
    val t = l.promptText(OpenStyle.Full, ReviewLedger.ClosedLimit(cfg.review.ledgerClosedLines.value), only)
    val full = if lookups then "every check of your instructions, the database look-ups included"
    else "every check of your instructions"
    if t.isEmpty then ""
    else
      "\n\nThis article has been reviewed before. Its review ledger follows: give a check for each OPEN finding " +
        "of yours, and do not raise again what it shows as closed unless the text has regressed. The ledger adds to " +
        s"your full review of the article — $full — and never replaces it.\n\n" +
        Prompt.data("review-ledger", t)

  // ── the critique checklist (docs/research-review-convergence.md §6.8) ─────────────────────────────

  /** Who stored a reason, as the checklist shows it. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def by(ctx: RunCtx, role: String): CritiqueReason.By =
    CritiqueReason.By(s"$role (agent run ${ctx.run.id.value.take(8)})")

  /** The skeptic's verified not-material rulings, as reasons to store. */
  private def notMaterial(ctx: RunCtx, reports: List[Report]): List[CritiqueReason] =
    reports
      .filter(_.reviewer == Reviewer.Skeptic)
      .flatMap(_.notMaterial)
      .map(_.modify(_.by).setTo(Some(by(ctx, "skeptic"))))

  /** The fixer's set-asides (of a finding, or of a pair alone), as the reasons its patch stores. */
  private def setAsideReasons(ctx: RunCtx, f: domain.research.workflows.Fix): List[CritiqueReason] =
    (f.setAside.map(a => CritiqueReason(a.pair.src, a.pair.dst, a.reason)) ++ f.pairsAside)
      .distinctBy(r => (r.src, r.dst))
      .map(_.modify(_.by).setTo(Some(by(ctx, "fixer"))))

  /** Store reasons through the run's gate (a dry run records them; its snapshots count them from the carry). A refusal
    * — the edge went meanwhile — is a warning, never a failed run.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def storeReasons(ctx: RunCtx, slug: Slug, rs: List[CritiqueReason])(using WritePermit, Creator.New): Unit =
    if rs.nonEmpty then
      val p = Article.Patch(critiqueReasons = rs.transformInto[List[api.research.CritiqueReason]])
      ctx.write(s"critique reasons of [[$slug]]: ${rs.map(_.ref.wire).mkString(", ")}", p.asJson)(
        site.articles.patch(slug, p).left.map(_.problems).map(_ => ())
      )(Right(())) match
        case Left(m)  => ctx.warn(s"critique reasons not stored: $m")
        case Right(_) => ()

  /** The skeptic's part of the brief: the checklist (§6.8), the open pairs it rules on shown in full — in the
    * confirming panel only to verify (§6.9).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def checklistText(s: Snapshot, confirming: Boolean): (String, List[CritiquePair]) =
    val (prompt, shown) = CritiquePair.promptText(
      s.critiques,
      CritiquePair.OpenLimit(cfg.review.critiquePairs.value),
      CritiquePair.ReasonedLimit(cfg.review.critiqueReasoned.value)
    )
    val t = prompt.value
    val task =
      if confirming then
        "This is the run's FINAL pass: it verifies. No ruling is owed; raise a missing-critique MAJOR only " +
          "for a pair the revision left open or broke, and only when the article states the criticised claim unqualified."
      else "Rule on every open pair shown in full."
    if t.isEmpty then ("", Nil)
    else
      (
        "\n\nThe article's critique checklist, built by code from the typed edges (a pair is addressed when both sources " +
          s"are cited in one paragraph; reasoned when a reason is stored; else open). $task\n\n" +
          Prompt.data("critique-checklist", t),
        shown
      )

  /** The rules reviewer's part: the stored critique reasons, so a wrong one can be challenged. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def reasonsText(s: Snapshot): String =
    val reasoned = s.critiques.filter(_.state == CritiqueState.Reasoned).take(cfg.review.critiqueReasoned.value)
    if reasoned.isEmpty then ""
    else
      "\n\nCritiques the article sets aside with a stored reason (the generated Method note counts them; check a " +
        "reason against the records like a Not used reason):\n\n" +
        Prompt.data(
          "critique-reasons",
          reasoned.map(p => s"- ${p.ref.wire}: ${p.reason.fold("")(w => s"$w")}").mkString("\n")
        )

  // ── steps ──────────────────────────────────────────────────────────────────────────────────────

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def snapshot(
      ctx: RunCtx,
      slug: Slug,
      unwritten: Option[domain.research.workflows.Fix.Body],
      reasons: List[CritiqueReason]
  ): Either[Problems, Snapshot] =
    site.articles.get(slug, ArticlesControllers.GetBrief(true)).left.map(_.problems).flatMap { v =>
      val a = v.article
      val body = unwritten.getOrElse(a.body)
      if body.value.trim.isEmpty then Left(Problem.Run.Needs(Problem.Run.Need.Body(Problem.Raw.of(slug))))
      else
        val cut = body.value.length > cfg.review.articleChars.value
        val text =
          if cut then domain.research.workflows.Fix.Body(body.value.take(cfg.review.articleChars.value)) else body
        // the stored body's cited sources; a dry run's unwritten body keeps those it still links
        val linked = AgentVerify.wikilinks(AgentVerify.Text(text.value)).toSet
        val cited =
          if unwritten.isEmpty then v.sourcesCited
          else v.sourcesCited.filter(c => linked(AgentVerify.Wikilink(c.citekey.value)))
        val canonical = Slug.assume(a.slug.value)
        // a dry run's reasons were never written: its checklist counts them all the same
        val critiques = site.articles.critiques(canonical, apiBody(text), if ctx.dryRun then reasons else Nil)
        Right(
          Snapshot(
            canonical,
            Title(a.title.value),
            Snapshot.Kind(a.kind.value),
            text,
            a.updatedAt.map(u => Snapshot.UpdatedAt(u.value)),
            Snapshot.Truncated(cut),
            site.articleStore.load(canonical).map(_.transformInto[Article]).flatMap(site.articles.coverageOf),
            cited,
            critiques
          )
        )
    }

  /** What code checks with certainty: [[mechanical]] on the body (with the generated sections in mind when the article
    * records a filter) and the coverage drift (#958). An article with no filter keeps its hand-written sections; the
    * run says so once. After a fix (`before`: the body the fixer revised) also the formatting errors `check_edits`
    * finds in the new body and not in the old one — what the edits broke.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def mechanicalOf(ctx: RunCtx, s: Snapshot, r: Int, before: Option[domain.research.workflows.Fix.Body])(using
      WritePermit
  ): List[Finding] =
    val body = mechanical(
      s.slug,
      s.kind,
      s.body,
      isTarget(s.body),
      generated = MechanicalGenerated(s.coverage.isDefined)
    )
    if s.coverage.isEmpty && r == 1 && !s.kind.value.trim.equalsIgnoreCase("index") then
      ctx.warn(
        s"the article records no filter: its Not used list and Method note are hand-written and unchecked — " +
          s"set the filter (histmersion article patch ${s.slug} --filter-…) to have them generated"
      )
    val drift = s.coverage.toList.flatMap(coverageDrift(_, Merged.Round(body.size + 1)))
    val formatting = before.toList
      .flatMap { b =>
        val corpus = site.articles.bodyCorpus(
          List(domainBody(b), domainBody(s.body)),
          generated = BodyCorpus.Generated(s.coverage.isDefined)
        )
        val old = corpus.formatErrors(b).toSet
        corpus.formatErrors(s.body).filterNot(old)
      }
      .zipWithIndex
      .map { (e, i) =>
        Finding(
          Finding.Id(s"M${body.size + drift.size + i + 1}"),
          Reviewer.Mechanical,
          Severity.Minor,
          Finding.Kind("formatting"),
          Finding.Where("body"),
          Finding.Quote(""),
          Finding.Defect(s"a formatting error the last edits introduced: ${e.sentence}"),
          Finding.Fix("repair the markup")
        )
      }
    body ++ drift ++ formatting

  /** Does `[[t]]` resolve — a citekey (or its unique short form) or an article slug? Resolved once per body, in three
    * queries, as the page renderer does.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def isTarget(body: domain.research.workflows.Fix.Body): Slug => Boolean =
    val resolve = site.articles.pageLinks(
      AgentVerify.wikilinks(AgentVerify.Text(body.value)).map(w => WikiLinks.Occurrence.Target(w.value))
    )
    t => resolve(WikiLinks.Occurrence.Target(t.value)).isDefined

  private def isCitekey(ck: Citekey): Boolean =
    site.sources.get(ck, body = SourcesControllers.GetBody(false)).left.map(Api.Error(_)).isRight

  /** What a quote may be checked against: a source's summary, findings, notes and body — what `get_source` shows.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def recordText(ck: Citekey): Option[AgentVerify.SourceBody] =
    site.sources.get(ck, body = SourcesControllers.GetBody(true)).left.map(Api.Error(_)).toOption.map { s =>
      AgentVerify.SourceBody(
        (s.source.summary.toList.map(_.value) ++ s.findings.map(_.claim.value) ++ s.source.notes.toList.map(_.value) ++
          s.source.ocrMarkdown.toList.map(_.value)).mkString("\n\n")
      )
    }

  /** [[recordText]] read once per source for one answer's checks (a reviewer cites a few records many times over).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def records(): Citekey => Option[AgentVerify.SourceBody] =
    val seen = java.util.concurrent.ConcurrentHashMap[String, Option[AgentVerify.SourceBody]]()
    ck => seen.computeIfAbsent(ck.value, _ => recordText(ck))

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  private def reviewInput(s: Snapshot): String =
    val cut = if s.truncated.value then s"\n(The body is cut at ${cfg.review.articleChars} characters.)" else ""
    s"Review the article [[${s.slug}]] — \"${s.title}\", kind ${s.kind}.$cut\n\n${Prompt.data("article", s.body.value)}" +
      generatedText(s)

  /** What the confirming panel is told (§6.9): it verifies; a new MAJOR is the next run's. */
  private val FinalNote =
    "\n\nThis is the run's FINAL pass: it confirms what the run fixed. Check your open findings and the text the run " +
      "changed; a MAJOR you raise for the first time that the run's edits did not cause is recorded for the next run, " +
      "not this one."

  /** The sources the article cites with each one's recorded status — what check 2 of the rules reviewer would otherwise
    * query for (the cold reader, who reads the article alone, never gets it).
    */
  private def citedText(s: Snapshot): String =
    if s.cited.isEmpty then ""
    else
      "\n\nThe sources the article cites, each with the status the database records for it (code read them):\n\n" +
        Prompt.data("cited-sources", citedLines(s.cited))

  /** The sections code generates from the article's filter (#958), shown after the body as the page shows them — data,
    * like the article, and not part of the body an edit can change.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  private def generatedText(s: Snapshot): String =
    s.generated.fold("")(g =>
      "\n\nAfter the body the page shows these sections, which CODE generates from the article's filter and its " +
        "stored reasons (the filter's sources it does not cite, each with its reason; the counts; the statuses; the " +
        s"disagreement edges). Check the reasons against the records; the text itself is not the writer's.\n\n${Prompt.data("generated-sections", g.value)}"
    )

  /** The three reviewers, in parallel, each with the ledger and asked to check its own open findings. The step numbers
    * are taken first, in a fixed order.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.UnnamedBoolean, "pending ADR 0027 (a Boolean argument is passed by name)")
  private def panel(
      ctx: RunCtx,
      s: Snapshot,
      r: Int,
      l: Ledger,
      fixable: Boolean,
      confirming: Boolean
  )(using WritePermit): Either[Halt, List[Report]] =
    val user = reviewInput(s) + (if confirming then FinalNote else "")
    def ledger(lookups: Boolean, only: Option[Reviewer] = None) = ledgerText(l, lookups, only)
    val (checklist, shown) = checklistText(s, confirming)
    // the final pass owes no rulings: it verifies the checklist, it does not work through it (§6.9)
    val critique =
      CritiqueRule(s.critiques, if confirming then Nil else shown, full = CritiqueRule.Full(true), s.body, minRatio)
    val seqs = ctx.reserve(3)
    def prior(rv: Reviewer) = Some(
      Prior(l.open.filter(_.reviewer == rv).map(_.finding), s.body, minRatio)
    )
    ctx.parallel(
      List(
        () =>
          ctx.llmAtSeen[RulesAnswer, Report](
            seqs(0),
            AgentRepo.StepRecord.Name(s"rules-$r"),
            StepAgent.RulesReviewer,
            Prompt.UserText(user + ledger(true) + citedText(s) + reasonsText(s)),
            ResearchAnswers.rules
          )((a, last, calls) =>
            checked(
              a.checkRules(
                LastRound(last.value),
                evidenceCheck(isCitekey, records(), minRatio),
                prior(Reviewer.Rules),
                spotRule(s, calls),
                Some(critique)
              )
            )
          ),
        // the cold reader reads only its own ledger findings: it judges the text, not the sources
        () =>
          ctx.llmAt[ColdReaderAnswer, Report](
            seqs(1),
            AgentRepo.StepRecord.Name(s"cold-reader-$r"),
            StepAgent.ColdReader,
            Prompt.UserText(user + ledger(false, Some(Reviewer.ColdReader))),
            ResearchAnswers.coldReader
          )((a, last) => checked(a.checkColdReader(LastRound(last.value), prior(Reviewer.ColdReader)))),
        () =>
          ctx.llmAt[SkepticAnswer, Report](
            seqs(2),
            AgentRepo.StepRecord.Name(s"skeptic-$r"),
            StepAgent.Skeptic,
            Prompt.UserText(user + ledger(true) + citedText(s) + checklist + ctx.notes),
            ResearchAnswers.skeptic
          )((a, last) =>
            checked(
              a.checkSkeptic(
                LastRound(last.value),
                isCitekey,
                records(),
                minRatio,
                prior(Reviewer.Skeptic),
                Some(critique)
              )
            )
          )
      )
    )

  /** What the rules reviewer's spot-checks are held to on a full pass (#1840): `agents.review.spot-checks` of the cited
    * claims (fewer when the article cites fewer sources in the corpus), each read by a tool call of the step. None when
    * nothing is required.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def spotRule(s: Snapshot, calls: List[AgentVerify.ToolUse]): Option[SpotRule] =
    val inCorpus = s.cited.filter(_.title.isDefined).map(_.citekey).distinct
    val required = spotChecksRequired(SpotCheckMin(cfg.review.spotChecks.value), CitedInCorpusCount(inCorpus.size))
    Option.when(required.value > 0)(
      SpotRule(
        SpotRule.Required(required.value),
        s.cited.map(c => Citekey.assume(c.citekey.value)).toSet,
        s.body,
        calls,
        minRatio
      )
    )

  private def agentOf(rv: Reviewer): StepAgent = rv match
    case Reviewer.ColdReader => StepAgent.ColdReader
    case Reviewer.Skeptic    => StepAgent.Skeptic
    case _                   => StepAgent.RulesReviewer

  /** A verification pass's re-checks, in parallel: one call per reviewer that owns a finding the fixer claims to have
    * fixed (none for the others), each given those findings, the edited passages, its part of the ledger and the
    * article. Its turns: `agents.review.recheck-turns` plus one per finding, never more than its agent's `max-turns`.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def recheck(
      ctx: RunCtx,
      s: Snapshot,
      r: Int,
      l: Ledger,
      edited: Edited
  )(using WritePermit): Either[Halt, List[Recheck]] =
    val who = Reviewers.filter(rv => l.claimed(rv).nonEmpty)
    val seqs = ctx.reserve(who.size)
    ctx.parallel(who.zip(seqs).map { (rv, seq) =>
      val asked = l.claimed(rv)
      val agent = agentOf(rv)
      val turns = definitions
        .agent(agent)
        .toOption
        .map(d =>
          AgentRepo.StepRecord
            .Turns(math.max(1, math.min(d.maxTurns.value, cfg.review.recheckTurns.value + asked.size)))
        )
      val ev =
        if rv == Reviewer.ColdReader then NoEvidence else evidenceCheck(isCitekey, records(), minRatio)
      val prior = Prior(asked.map(_.finding), s.body, minRatio)
      // the person's notes reach the skeptic (and the fixer), never the other reviewers
      val notes = if rv == Reviewer.Skeptic then ctx.notes else ""
      () =>
        ctx.llmAt[RecheckAnswer, Recheck](
          seq,
          AgentRepo.StepRecord.Name(s"${rv.wire}-check-$r"),
          agent,
          Prompt.UserText(recheckInput(s, rv, l, asked, edited) + notes),
          ResearchAnswers.recheck,
          None,
          turns
        )((a, last) => checked(rv.checkRecheck(a, prior, edited.text, ev, LastRound(last.value), s.critiques)))
    })

  /** What a re-check reads: the findings to verify (in full, with their evidence and the fixer's claim), the edited
    * passages, its own closed findings and the lessons, then the article.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  private def recheckInput(
      s: Snapshot,
      rv: Reviewer,
      l: Ledger,
      asked: List[Entry],
      edited: Edited
  ): String =
    val ids = asked.map(_.id).mkString(", ")
    val toCheck =
      l.modify(_.entries).setTo(asked).merged(Closure.Round(0)).findingsText(l.notes.map((k, v) => (k.value, v)))
    val rest = l
      .modify(_.entries)
      .setTo(l.entries.filterNot(e => asked.exists(_.id == e.id)))
      .promptText(OpenStyle.Lines, ReviewLedger.ClosedLimit(cfg.review.ledgerClosedLines.value), Some(rv))
    val passages = if edited.isEmpty then "(no passage changed)" else edited.render
    s"VERIFICATION PASS on the article [[${s.slug}]] — \"${s.title}\", kind ${s.kind}. The fixer revised it and claims " +
      s"to have fixed these findings of yours: $ids. Give one check per finding against the CURRENT article, then look " +
      "for regressions in the edited passages only (outside them, report only a factual error, with evidence).\n\n" +
      Prompt.data("findings-to-check", toCheck) + "\n\n" + Prompt.data("edited-passages", passages) +
      (if rest.isEmpty then "" else "\n\n" + Prompt.data("review-ledger", rest)) + "\n\n" +
      Prompt.data("article", s.body.value) + (if rv == Reviewer.ColdReader then "" else generatedText(s) + citedText(s))

  /** The skeptic's verified corrections, routed through the approval gate. */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def propose(ctx: RunCtx, m: Merged)(using WritePermit)(using Creator.New): List[String] =
    m.proposals.map { p =>
      val o = approvals.propose(ctx, p)
      o match
        case SourceProposals.Outcome.Recorded(id, w) => ctx.warn(s"approval $id waits for a person: $w")
        case SourceProposals.Outcome.Failed(w)       => ctx.warn(s"proposal not applied: ${w.sentence}")
        case _                                       => ()
      o.line
    }

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def fixerStep(r: Int): AgentRepo.StepRecord.Name = AgentRepo.StepRecord.Name(s"fixer-$r")

  /** The fixer: every open finding to answer, with the ledger's history, and the critique work code worked out (§6.9) —
    * where each missing critique goes, the paragraphs that name a partner they do not cite. Its revision is checked
    * with the guards: the pairing repair, the pairs its edits leave unanswered or bring in, the closed findings they
    * would reopen. `reasons`: the critique reasons this run stored (a dry run's count as stored).
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  @tolerated(LintRule.G44PlainDef, "pending G1 (the parameter takes the newtype, not its raw value)")
  private def fixer(
      ctx: RunCtx,
      s: Snapshot,
      m: Merged,
      l: Ledger,
      r: Int,
      reasons: List[CritiqueReason]
  )(using WritePermit): Either[Halt, domain.research.workflows.Fix] =
    val explain = m.explainBack.fold("")(e => s"\n\nThe cold reader's explain-back: $e")
    val history = l.promptText(OpenStyle.Omit, ReviewLedger.ClosedLimit(cfg.review.ledgerClosedLines.value))
    val ledger = if history.isEmpty then ""
    else
      "\n\nWhat earlier passes closed, and the lessons — do not undo a fix, " +
        "and follow every lesson:\n\n" + Prompt.data("review-ledger", history)
    val user = s"Answer every finding on the article [[${s.slug}]] — \"${s.title}\", kind ${s.kind} — with edits to " +
      "the text below (anchors copied from it exactly)" +
      (if s.coverage.isDefined then ", and with `reasons` for the sources of its filter it leaves out" else "") +
      ".\n\n" + Prompt.data("article", s.body.value) + generatedText(s) + citedText(s) +
      s"\n\nThe open findings after pass $r:\n\n${m.findingsText(l.notes.map((k, v) => (k.value, v)))}$explain" +
      critiqueWork(s, m, l) + ledger + ctx.notes
    // more findings, more lookups: the fixer's turns grow with them (agents.review.fixer-turns-*)
    val turns = definitions
      .agent(StepAgent.Fixer)
      .toOption
      .map(d =>
        AgentRepo.StepRecord.Turns(
          fixerTurns(
            d.maxTurns.value,
            m,
            cfg.review.fixerTurnsPerFinding.value,
            TurnCap(cfg.review.fixerTurnsCap.value)
          )
        )
      )
    // the checklist and the citations of a body, read once per body (a revision is checked several times)
    val extra = if ctx.dryRun then reasons else Nil
    val pairsMemo = java.util.concurrent.ConcurrentHashMap[String, List[CritiquePair]]()
    val citedMemo = java.util.concurrent.ConcurrentHashMap[String, Set[String]]()
    def pairsOf(b: domain.research.workflows.Fix.Body) =
      if b == s.body then s.critiques
      else
        pairsMemo.computeIfAbsent(
          b.value,
          x => site.articles.critiques(s.slug, Article.Body(x), extra)
        )
    def cites(b: domain.research.workflows.Fix.Body, ck: Citekey) =
      citedMemo.computeIfAbsent(
        b.value,
        x => site.articles.citedSources(Article.Body(x)).map(c => c.value: String).toSet
      )(ck.value)
    def answered(b: domain.research.workflows.Fix.Body, ref: CritiqueRef) =
      CritiquePair.find(pairsOf(b), ref).exists(!_.open)
    val guards = FixGuards(
      pairsOf,
      (b0, b1) => l.guard(b0, b1, answered, cites, minRatio),
      b =>
        val (repaired, hits) = site.articles.repairPairing(apiBody(b))
        (domain.research.workflows.Fix.Body(repaired.value), hits)
    )
    ctx.llm[FixerAnswer, domain.research.workflows.Fix](
      fixerStep(r),
      StepAgent.Fixer,
      Prompt.UserText(user),
      ResearchAnswers.fixer,
      Some(RunCtx.MaxTokens(cfg.review.fixerMaxTokens.value)),
      turns
    ) { (a, last) =>
      val corpus =
        site.articles.bodyCorpus(
          domainBody(s.body) :: Option(a.edits)
            .getOrElse(Nil)
            .flatMap(_.text)
            .map(t => domain.research.Article.Body(t.value)),
          generated = BodyCorpus.Generated(s.coverage.isDefined)
        )
      checked(
        a.checkFix(
          m,
          s.slug,
          s.body,
          s.kind,
          corpus,
          isCitekey,
          records(),
          minRatio,
          LastRound(last.value),
          s.coverage,
          s.critiques,
          Some(guards)
        )
      )
    }

  /** The critique work of a fix (§6.9), as the fixer reads it (`<critique-work>`): for each open missing-critique
    * finding, the paragraph its critique goes in (the one its quote is in, when that cites the criticised work) — the
    * ones found not fixed twice or more first, flagged; then the paragraphs that name a disagreement partner they do
    * not cite where code cannot tell which work the name means. Code appends a citekey itself where the name is
    * unambiguous, after the fix.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def critiqueWork(s: Snapshot, m: Merged, l: Ledger): String =
    val (hits, resolved) = site.articles.pairing(apiBody(s.body))
    val resolve = resolved
    val units = CritiquePair.units(domainBody(s.body))
    def near(f: Finding) =
      Option(
        units.indexWhere(u =>
          f.quote.value.trim.nonEmpty && AgentVerify
            .findQuote(
              f.quote,
              AgentVerify.SourceBody(u.text.value),
              minRatio
            )
            .accepted
        )
      )
        .filter(_ >= 0)
        .map(CritiquePairing.Instruction.Near(_))
    val stubborn = l.stubborn().map(_.id).toSet
    val critiques = m.findings
      .filter(f => f.isMissingCritique && f.pair.isDefined)
      .sortBy(f => (!stubborn(f.id), !f.major))
      .flatMap { f =>
        f.pair
          .flatMap(CritiquePair.find(s.critiques, _))
          .filter(_.open)
          .flatMap(p =>
            CritiquePairing.instruction(domainBody(s.body), p, resolve, near(f)).map { line =>
              val flag = l
                .entry(f.id)
                .filter(e => stubborn(e.id))
                .fold("")(e =>
                  s" [not fixed ${e.notFixedCount} times — the critique must sit in the same paragraph as the work it answers, both cited]"
                )
              s"- ${f.id}$flag: $line"
            }
          )
      }
    val named = hits.filterNot(_.mechanical.mechanical).map(x => s"- ${x.line}")
    if critiques.isEmpty && named.isEmpty then ""
    else
      "\n\nThe critique work, worked out by code from the checklist (a pair is answered when both sources are cited in one " +
        "paragraph, or set aside with a reason; code checks it after your edits, and appends a citekey itself where a paragraph " +
        "already names that work's author unambiguously):\n\n" +
        Prompt.data("critique-work", (critiques ++ named).mkString("\n"))

  /** The one write of a round: the revised body, guarded by the snapshot's token. A 412 (someone else wrote the article
    * meanwhile) drops this fix — the next round reviews their text — and never overwrites it.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def write(ctx: RunCtx, s: Snapshot, f: domain.research.workflows.Fix, r: Int, after: Ledger)(using
      WritePermit
  )(using Creator.New): Either[Problems, Amended] =
    val bodyChanged = f.body.value.trim != s.body.value.trim
    if !bodyChanged && f.reasons.isEmpty && f.setAside.isEmpty && f.pairsAside.isEmpty then
      persist(ctx, after)
      Right(Amended(written = Amended.Written(false), None, conflict = Amended.Conflict(false)))
    else
      val p = Article.Patch(
        body = Option.when(bodyChanged)(f.body),
        reasons = f.reasons,
        ifUpdatedAt = s.updatedAt.map(u => Article.Row.UpdatedAt(u.value)),
        critiqueReasons = setAsideReasons(ctx, f).transformInto[List[api.research.CritiqueReason]]
      )
      // a dry run: not written — the next round reviews the revision in memory
      ctx.write(
        s"patch article [[${s.slug}]] (round $r): ${f.applied.size} finding(s) answered, ${f.edits.size} edit(s)" +
          (if f.setAside.isEmpty && f.pairsAside.isEmpty then ""
           else s", ${f.setAside.size + f.pairsAside.size} critique(s) set aside") +
          (if f.repairs.isEmpty then "" else s", ${f.repairs.size} citation(s) added by the pairing repair"),
        p.asJson
      )(site.articles.patch(s.slug, p).map(_ => true))(Right(false)) match
        case Right(false) =>
          persist(ctx, after)
          Right(Amended(written = Amended.Written(false), None, conflict = Amended.Conflict(false)))
        case Right(_) =>
          persist(ctx, after)
          Right(
            Amended(
              written = Amended.Written(true),
              site.articleStore.latestVersion(s.slug).map(v => Amended.PreviousVersion(v.value)),
              conflict = Amended.Conflict(false)
            )
          )
        case Left(e) if e.code.contains(Api.Error.Code(Write.CodePrecondition)) =>
          ctx.warn(s"round $r: the article changed while the fixer worked; the fix was not written")
          Right(Amended(written = Amended.Written(false), None, conflict = Amended.Conflict(true)))
        case Left(e) => Left(e.problems)

  /** Bookkeeping: one `log` line, the article's ONE backlog item listing its open MAJORs (#934) — created, rewritten,
    * or closed when none is left — and the ledger, which keeps the item's id. An open item of the article the ledger
    * lost track of is rewritten rather than duplicated; the per-finding items earlier runs left for it, and any second
    * item, are closed as superseded.
    */
  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def record(ctx: RunCtx, slug: Slug, end: End)(using
      WritePermit
  )(using Creator.New): Either[Problems, String] =
    val st = end.state
    val c = st.carry
    val last = st.merged
    val outcome =
      domain.research.workflows.Outcome(
        slug,
        domain.research.workflows.Outcome.Rounds(end.round),
        last.verdict,
        last.majors,
        domain.research.workflows.Outcome.Applied(c.applied),
        domain.research.workflows.Outcome.Rejected(c.rejectedCount),
        domain.research.workflows.Outcome.Fixed(c.fixed),
        domain.research.workflows.Outcome.Approvals(last.proposals.size)
      )
    val ledger = persist(ctx, backlog(ctx, slug, c.ledger))
    // the checklist as the run leaves it: the stored body (a dry run's revision held in memory)
    val body =
      st.unwritten
        .orElse(
          site.articles
            .get(slug, brief = ArticlesControllers.GetBrief(true))
            .toOption
            .map(v => domain.research.workflows.Fix.Body(v.article.body.value))
        )
        .getOrElse(st.snap.body)
    val pairs = site.articles.critiques(slug, apiBody(body), if ctx.dryRun then c.reasons else Nil)
    val line = outcome.logLine(last, runId(ctx)) +
      (if end.confirmed then ", confirmed by a full panel" else "") +
      (if end.deferred.isEmpty then ""
       else
         s"; ${Plural.Noun("new MAJOR").counted(end.deferred.size.toLong)} of the final pass deferred to the next run") +
      s"; ledger ${ledger.entries.count(_.status == domain.research.workflows.Status.Fixed)} fixed, ${ledger.open.size} open" +
      (if pairs.isEmpty then "" else s"; critiques ${CritiquePair.summary(pairs)}")
    PipelineDef.log(site.workLists, ctx, PipelineDef.LogLine(line)).map(_.value)

  @tolerated(LintRule.G44, "pending G44 (raw value only in the newtype's companion or at a lifted boundary)")
  private def backlog(ctx: RunCtx, slug: Slug, l: Ledger)(using WritePermit): Ledger =
    val tasks = api.automation.queue.Docket.Tasks.label
    val open = site.queues.list(api.automation.queue.Docket.Tasks, QueueScope.Open)
    // the ledger's item, else the article's collapsed item it lost track of (#934: never a second one)
    val current = l.task
      .flatMap(i => site.queues.get(QueueItemId(i.value)))
      .filter(i => i.list == tasks && i.status.value == Queue.Open)
      .orElse(
        open
          .filter(i => ReviewLedger.articleTask(slug, ReviewLedger.TaskText(i.text.value)))
          .sortBy(_.id)
          .headOption
      )
    val kept = l.taskText(runId(ctx)) match
      case Some(taskText) =>
        val text = taskText.value
        ctx.warn(text)
        current match
          case Some(item) =>
            val p = QueuePatch(text = Some(QueueItem.Text(text)))
            ctx.write(s"tasks item #${item.id} rewritten", p.asJson)(
              site.workLists.patch(QueueItemId(item.id.value), p).toOption.map(_.id)
            )(
              Some(item.id)
            )
          case None =>
            val add = PipelineDef.entry(ctx, QueueItem.Text(text), Some(QueueItem.Topic("agent review")))
            ctx.write("tasks item", add.asJson)(
              site.workLists.record(WorkListControllers.ListName(tasks.value), add, ctx.creator).toOption.map(_.id)
            )(None)
      case None =>
        current.foreach { item =>
          val p =
            QueuePatch(
              status = Some(QueueItem.Status(Queue.Done)),
              reason = Some(Queue.Rationale(s"no MAJOR open after agent run ${ctx.run.id.value.take(8)}"))
            )
          val _ =
            ctx.write(s"tasks item #${item.id} done", p.asJson)(
              site.workLists.patch(QueueItemId(item.id.value), p).map(_ => ())
            )(
              Right(())
            )
        }
        None
    // the items runs before #934 left, one per finding, and any second collapsed item of the article:
    // superseded by the one item (or by none open)
    open
      .filter(i =>
        !current.exists(_.id == i.id) && !kept.contains(i.id) &&
          (ReviewLedger.legacyTask(slug, ReviewLedger.TaskText(i.text.value)) ||
            ReviewLedger.articleTask(slug, ReviewLedger.TaskText(i.text.value)))
      )
      .foreach { item =>
        val why = kept.fold(s"no MAJOR open after agent run ${ctx.run.id.value.take(8)}")(id =>
          s"superseded by #$id (one item per article)"
        )
        val p =
          QueuePatch(
            status = Some(QueueItem.Status(Queue.Done)),
            reason = Some(Queue.Rationale(why))
          )
        val _ =
          ctx.write(s"tasks item #${item.id} done", p.asJson)(
            site.workLists.patch(QueueItemId(item.id.value), p).map(_ => ())
          )(Right(()))
      }
    l.modify(_.task).setTo(kept.map(id => Ledger.Task(id.value)))
