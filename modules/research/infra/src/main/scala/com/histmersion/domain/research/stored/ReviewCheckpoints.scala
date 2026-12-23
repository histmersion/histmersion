package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunSteps}
import domain.automation.approvals.ApprovalService
import domain.automation.subjects.{Approval, OpenWork, Subject}
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.sources.Source
import domain.research.articles.{Article, Coverage, Critique, Draft, Slug}
import domain.research.articles.review.Ledger
import domain.research.workflows.ReviewArticle
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec
import hearth.kindlings.jsoniterjson.codec.JsonCodec.given
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[research] object ReviewCheckpoints:
  def codecs: ReviewArticle.Codecs = Codecs()

  final private class Codecs extends ReviewArticle.Codecs:
    def started: RunSteps.Codec[ReviewArticle.Started] = new RunSteps.Codec[ReviewArticle.Started]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, ReviewArticle.Started] =
        StartedRow
          .started(Text.raw(output))
          .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: ReviewArticle.Started): Checkpoint.Output = Text.output(StartedRow.written(value))
    def ledger: RunSteps.Codec[Ledger] = new RunSteps.Codec[Ledger]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, Ledger] =
        LedgerStored
          .ledger(Text.raw(output))
          .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: Ledger): Checkpoint.Output = Text.output(LedgerStored.written(value))
    def snapshot: RunSteps.Codec[ReviewArticle.Snapshot] =
      codec[SnapshotRow, ReviewArticle.Snapshot](_.snapshot, SnapshotRow.of)
    def mechanical: RunSteps.Codec[Vector[Ledger.Finding]] =
      codec[Vector[LedgerStored.Finding], Vector[Ledger.Finding]](all, _.map(LedgerStored.finding))(using
        summon[KindlingsJsonValueCodec[Vector[LedgerStored.Finding]]]
      )
    def report: RunSteps.Codec[ReviewArticle.Report] = codec[ReportRow, ReviewArticle.Report](_.report, ReportRow.of)
    def merged: RunSteps.Codec[ReviewArticle.Merged] = codec[MergedRow, ReviewArticle.Merged](_.merged, MergedRow.of)
    def proposals: RunSteps.Codec[Vector[ReviewArticle.Line]] =
      codec[Vector[ReviewArticle.Line], Vector[ReviewArticle.Line]](Some(_), identity)(using
        summon[KindlingsJsonValueCodec[Vector[ReviewArticle.Line]]]
      )
    def fix: RunSteps.Codec[ReviewArticle.Fix] = codec[FixRow, ReviewArticle.Fix](_.fix, FixRow.of)
    def patched: RunSteps.Codec[ReviewArticle.Patched] =
      codec[PatchedRow, ReviewArticle.Patched](row => Some(row.patched), PatchedRow.of)
    def recheck: RunSteps.Codec[Ledger.Recheck] = codec[RecheckRow, Ledger.Recheck](_.recheck, RecheckRow.of)
    def record: RunSteps.Codec[ReviewArticle.Line] =
      codec[ReviewArticle.Line, ReviewArticle.Line](Some(_), identity)

  enum StatusWord derives KindlingsJsonValueCodec:
    @named("foundational") case Foundational
    @named("current") case Current
    @named("contested") case Contested
    @named("superseded") case Superseded
    @named("debunked") case Debunked
    @named("retracted") case Retracted
    @named("unassessed") case Unassessed

  enum EdgeWord derives KindlingsJsonValueCodec:
    @named("references") case References
    @named("challenges") case Challenges
    @named("refutes") case Refutes
    @named("updates") case Updates
    @named("superseded_by") case SupersededBy
    @named("supersedes") case Supersedes
    @named("confirms") case Confirms
    @named("cites") case Cites
    @named("foundational_for") case FoundationalFor
    @named("compilation_of") case CompilationOf
    @named("review_of") case ReviewOf
    @named("verifies") case Verifies

  enum StateWord derives KindlingsJsonValueCodec:
    @named("addressed") case Addressed
    @named("reasoned") case Reasoned
    @named("open") case Open

  enum DriftWord derives KindlingsJsonValueCodec:
    @named("unplaced") case Unplaced
    @named("reason-for-cited") case ReasonForCited
    @named("reason-outside-filter") case ReasonOutside

  enum VerdictWord derives KindlingsJsonValueCodec:
    @named("PASS") case Pass
    @named("MINOR") case Minor
    @named("MAJOR") case Major

  enum OpWord derives KindlingsJsonValueCodec:
    @named("replace") case Replace
    @named("insertAfter") case InsertAfter
    @named("insertBefore") case InsertBefore
    @named("delete") case Delete

  final case class ReferenceRow(
      citekey: Citekey,
      title: Option[Source.Title],
      year: Option[Year],
      status: Option[StatusWord],
      authors: Option[Vector[Source.Author]],
      doi: Option[Source.Doi]
  ) derives KindlingsJsonValueCodec:
    def reference: ReviewArticle.Snapshot.Reference =
      ReviewArticle.Snapshot.Reference(
        citekey = citekey,
        title = title,
        year = year,
        status = status.map(_.transformInto[Source.Status]),
        authors = authors.getOrElse(Vector.empty),
        doi = doi
      )

  object ReferenceRow:
    def of(reference: ReviewArticle.Snapshot.Reference): ReferenceRow =
      ReferenceRow(
        citekey = reference.citekey,
        title = reference.title,
        year = reference.year,
        status = reference.status.map(_.transformInto[StatusWord]),
        authors = Some(reference.authors),
        doi = reference.doi
      )

  final case class SideRow(
      citekey: Citekey,
      title: Option[Source.Title],
      year: Option[Year],
      cited: Option[Boolean],
      mentions: Option[Critique.Mentions]
  ) derives KindlingsJsonValueCodec:
    def side: Critique.Side =
      Critique.Side(
        citekey = citekey,
        title = title,
        year = year,
        citing = if cited.contains(true) then Critique.Citing.Cited else Critique.Citing.Uncited,
        mentions = mentions.getOrElse(Critique.Mentions(0))
      )

  object SideRow:
    def of(side: Critique.Side): SideRow =
      SideRow(
        citekey = side.citekey,
        title = side.title,
        year = side.year,
        cited = Some(side.citing == Critique.Citing.Cited),
        mentions = Some(side.mentions)
      )

  final case class CritiqueRow(
      src: SideRow,
      kinds: Option[Vector[EdgeWord]],
      dst: SideRow,
      state: StateWord,
      reason: Option[Article.Rationale],
      reasonBy: Option[Critique.Setter]
  ) derives KindlingsJsonValueCodec:
    def critique(slug: Slug): Critique =
      Critique(
        src = src.side,
        kinds = kinds.getOrElse(Vector.empty).map(_.transformInto[Edge.Kind]),
        dst = dst.side,
        state = state.transformInto[Critique.State],
        reason = reason.map(text =>
          Critique.Reason(
            slug = slug,
            src = src.citekey,
            dst = dst.citekey,
            text = text,
            by = reasonBy.getOrElse(Critique.Setter.person)
          )
        )
      )

  object CritiqueRow:
    def of(critique: Critique): CritiqueRow =
      CritiqueRow(
        src = SideRow.of(critique.src),
        kinds = Some(critique.kinds.map(_.transformInto[EdgeWord])),
        dst = SideRow.of(critique.dst),
        state = critique.state.transformInto[StateWord],
        reason = critique.reason.map(_.text),
        reasonBy = critique.reason.map(_.by)
      )

  final case class CoveredRow(
      citekey: Citekey,
      title: Source.Title,
      year: Option[Year],
      status: StatusWord,
      authors: Option[Vector[Source.Author]]
  ) derives KindlingsJsonValueCodec:
    def reference: ReviewArticle.Snapshot.Reference =
      ReviewArticle.Snapshot.Reference(
        citekey = citekey,
        title = Some(title),
        year = year,
        status = Some(status.transformInto[Source.Status]),
        authors = authors.getOrElse(Vector.empty),
        doi = None
      )

  object CoveredRow:
    def of(reference: ReviewArticle.Snapshot.Reference): Option[CoveredRow] =
      for
        title <- reference.title
        status <- reference.status
      yield CoveredRow(
        citekey = reference.citekey,
        title = title,
        year = reference.year,
        status = status.transformInto[StatusWord],
        authors = Some(reference.authors)
      )

  final case class UnusedRow(source: CoveredRow, reason: Option[Article.Rationale]) derives KindlingsJsonValueCodec

  final case class TallyRow(status: StatusWord, count: Coverage.Count) derives KindlingsJsonValueCodec

  final case class EdgeRow(from: Citekey, kind: EdgeWord, to: Citekey) derives KindlingsJsonValueCodec

  final case class SearchRow(query: Article.Filter.Query, total: Coverage.Count, cited: Option[Vector[Citekey]])
      derives KindlingsJsonValueCodec

  final case class ReasonRow(citekey: Citekey, reason: Article.Rationale) derives KindlingsJsonValueCodec

  final case class DriftRow(kind: DriftWord, citekeys: Option[Vector[Citekey]]) derives KindlingsJsonValueCodec

  final case class LeadRow(
      eventId: ReviewArticle.Snapshot.Lead.Event,
      label: ReviewArticle.Snapshot.Lead.Label,
      kind: ReviewArticle.Snapshot.Lead.Kind,
      years: ReviewArticle.Snapshot.Lead.Years,
      size: Option[ReviewArticle.Snapshot.Lead.Size],
      findingsNear: ReviewArticle.Snapshot.Lead.Near,
      provider: ReviewArticle.Snapshot.Lead.Provider
  ) derives KindlingsJsonValueCodec

  final case class FilteredRow(
      slug: Option[Slug],
      filter: CoverageStored,
      filterLine: ReviewArticle.Snapshot.Line,
      total: Coverage.Count,
      checked: Coverage.Count,
      cited: Option[Vector[CoveredRow]],
      notUsed: Option[Vector[UnusedRow]],
      citedOutside: Option[Vector[Citekey]],
      statuses: Option[Vector[TallyRow]],
      edges: Option[Vector[EdgeRow]],
      searches: Option[Vector[SearchRow]],
      reasons: Option[Vector[ReasonRow]],
      drift: Option[Vector[DriftRow]],
      eventLeads: Option[Vector[LeadRow]],
      critiques: Option[Vector[CritiqueRow]]
  ) derives KindlingsJsonValueCodec:
    def filtered(article: Slug): ReviewArticle.Snapshot.Filtered =
      ReviewArticle.Snapshot.Filtered(
        filter = filter.filter,
        line = filterLine,
        total = total,
        checked = checked,
        cited = cited.getOrElse(Vector.empty).map(_.reference),
        notUsed = notUsed
          .getOrElse(Vector.empty)
          .map(unused => ReviewArticle.Snapshot.Unused(unused.source.reference, unused.reason)),
        citedOutside = citedOutside.getOrElse(Vector.empty),
        statuses = statuses
          .getOrElse(Vector.empty)
          .map(tally => Coverage.Tally(tally.status.transformInto[Source.Status], tally.count)),
        edges = edges
          .getOrElse(Vector.empty)
          .map(edge => Cited.Graph.Link(from = edge.from, to = edge.to, kind = edge.kind.transformInto[Edge.Kind])),
        searches = searches
          .getOrElse(Vector.empty)
          .map(search => Coverage.Search(search.query, search.total, search.cited.getOrElse(Vector.empty))),
        reasons = reasons
          .getOrElse(Vector.empty)
          .map(reason => Coverage.Reason(Article.Target.lift.carried(reason.citekey), reason.reason)),
        drift = drift
          .getOrElse(Vector.empty)
          .map(found =>
            Coverage.Drift(
              found.kind.transformInto[Coverage.Drift.Kind],
              found.citekeys.getOrElse(Vector.empty).map(Article.Target.lift.carried(_))
            )
          ),
        leads = eventLeads
          .getOrElse(Vector.empty)
          .map(lead =>
            ReviewArticle.Snapshot.Lead(
              event = lead.eventId,
              label = lead.label,
              kind = lead.kind,
              years = lead.years,
              size = lead.size,
              near = lead.findingsNear,
              provider = lead.provider
            )
          ),
        critiques = critiques.getOrElse(Vector.empty).map(_.critique(article))
      )

  object FilteredRow:
    def of(article: Slug, filtered: ReviewArticle.Snapshot.Filtered): FilteredRow =
      FilteredRow(
        slug = Some(article),
        filter = CoverageStored(
          query = filtered.filter.query,
          topics = filtered.filter.topics,
          tags = filtered.filter.tags,
          status = filtered.filter.status,
          places = filtered.filter.places,
          authors = filtered.filter.authors,
          from = filtered.filter.from,
          to = filtered.filter.to,
          extraQueries = filtered.filter.extraQueries
        ),
        filterLine = filtered.line,
        total = filtered.total,
        checked = filtered.checked,
        cited = Some(filtered.cited.flatMap(CoveredRow.of)),
        notUsed = Some(
          filtered.notUsed.flatMap(unused =>
            CoveredRow.of(unused.source).map(source => UnusedRow(source, unused.reason))
          )
        ),
        citedOutside = Some(filtered.citedOutside),
        statuses = Some(filtered.statuses.map(tally => TallyRow(tally.status.transformInto[StatusWord], tally.count))),
        edges = Some(
          filtered.edges.map(edge => EdgeRow(from = edge.from, kind = edge.kind.transformInto[EdgeWord], to = edge.to))
        ),
        searches = Some(filtered.searches.map(search => SearchRow(search.query, search.total, Some(search.cited)))),
        reasons = Some(
          filtered.reasons.flatMap(reason => Citekey.lift.parsed(reason.target).toOption.map(ReasonRow(_, reason.text)))
        ),
        drift = Some(
          filtered.drift.map(found =>
            DriftRow(
              found.kind.transformInto[DriftWord],
              Some(found.targets.flatMap(target => Citekey.lift.parsed(target).toOption))
            )
          )
        ),
        eventLeads = Some(
          filtered.leads.map(lead =>
            LeadRow(
              eventId = lead.event,
              label = lead.label,
              kind = lead.kind,
              years = lead.years,
              size = lead.size,
              findingsNear = lead.near,
              provider = lead.provider
            )
          )
        ),
        critiques = Some(filtered.critiques.map(CritiqueRow.of))
      )

  final case class SnapshotRow(
      slug: Slug,
      title: Article.Title,
      kind: Article.Kind.Word,
      body: Article.Body,
      updatedAt: Option[Article.Time],
      truncated: Boolean,
      coverage: Option[FilteredRow],
      cited: Option[Vector[ReferenceRow]],
      critiques: Option[Vector[CritiqueRow]]
  ) derives KindlingsJsonValueCodec:
    def snapshot: Option[ReviewArticle.Snapshot] =
      Some(
        ReviewArticle.Snapshot(
          slug = slug,
          title = title,
          kind = kind,
          body = body,
          updatedAt = updatedAt,
          truncated =
            if truncated then ReviewArticle.Snapshot.Truncated.Truncated else ReviewArticle.Snapshot.Truncated.Whole,
          coverage = coverage.map(_.filtered(slug)),
          cited = cited.getOrElse(Vector.empty).map(_.reference),
          critiques = critiques.getOrElse(Vector.empty).map(_.critique(slug))
        )
      )

  object SnapshotRow:
    def of(snapshot: ReviewArticle.Snapshot): SnapshotRow =
      SnapshotRow(
        slug = snapshot.slug,
        title = snapshot.title,
        kind = snapshot.kind,
        body = snapshot.body,
        updatedAt = snapshot.updatedAt,
        truncated = snapshot.truncated == ReviewArticle.Snapshot.Truncated.Truncated,
        coverage = snapshot.coverage.map(FilteredRow.of(snapshot.slug, _)),
        cited = Some(snapshot.cited.map(ReferenceRow.of)),
        critiques = Some(snapshot.critiques.map(CritiqueRow.of))
      )

  final case class ProposalRow(
      kind: Approval.Kind,
      citekey: Subject,
      status: Option[OpenWork.Text],
      edgeKind: Option[OpenWork.Text],
      target: Option[Subject],
      evidence: Option[OpenWork.Text],
      quote: Option[OpenWork.Text]
  ) derives KindlingsJsonValueCodec

  final case class CheckRow(
      id: Ledger.Finding.Id,
      fixed: Boolean,
      quote: Ledger.Closure.Quote,
      note: Ledger.Closure.Note
  ) derives KindlingsJsonValueCodec:
    def check: Ledger.Check =
      Ledger.Check(
        id = id,
        fixed = if fixed then Ledger.Check.Fixed.Fixed else Ledger.Check.Fixed.Unfixed,
        quote = quote,
        note = note
      )

  object CheckRow:
    def of(check: Ledger.Check): CheckRow =
      CheckRow(id = check.id, fixed = check.fixed == Ledger.Check.Fixed.Fixed, quote = check.quote, note = check.note)

  final case class SpotRow(
      citekey: Citekey,
      claim: ReviewArticle.SpotCheck.Claim,
      verdict: ReviewArticle.SpotCheck.Verdict,
      recordQuote: Ledger.Evidence.Quote,
      ratio: Ledger.Evidence.Ratio,
      tool: ReviewArticle.SpotCheck.Tool
  ) derives KindlingsJsonValueCodec

  final case class AsideRow(src: Citekey, dst: Citekey, reason: Article.Rationale, by: Option[Critique.Setter])
      derives KindlingsJsonValueCodec:
    def aside: ReviewArticle.Aside = ReviewArticle.Aside(Ledger.Pair(src = src, dst = dst), reason, by)

  object AsideRow:
    def of(aside: ReviewArticle.Aside): AsideRow =
      AsideRow(src = aside.pair.src, dst = aside.pair.dst, reason = aside.reason, by = aside.by)

  final case class ReportRow(
      reviewer: Ledger.Reviewer.Wire,
      verdict: VerdictWord,
      findings: Vector[LedgerStored.Finding],
      explainBack: Option[ReviewArticle.ExplainBack],
      emptySlots: Option[Vector[ReviewArticle.Slot]],
      proposals: Option[Vector[ProposalRow]],
      checks: Option[Vector[CheckRow]],
      spotChecks: Option[Vector[SpotRow]],
      notMaterial: Option[Vector[AsideRow]]
  ) derives KindlingsJsonValueCodec:
    def report: Option[ReviewArticle.Report] =
      for
        named <- Ledger.Reviewer.read(reviewer)
        found <- all(findings)
      yield ReviewArticle.Report(
        reviewer = named,
        verdict = verdict.transformInto[ReviewArticle.Verdict],
        findings = found,
        explainBack = explainBack,
        emptySlots = emptySlots.getOrElse(Vector.empty),
        proposals = proposals.getOrElse(Vector.empty).map(_.transformInto[ApprovalService.SourceProposal]),
        checks = checks.getOrElse(Vector.empty).map(_.check),
        spotChecks = spotChecks.getOrElse(Vector.empty).map(_.transformInto[ReviewArticle.SpotCheck]),
        notMaterial = notMaterial.getOrElse(Vector.empty).map(_.aside)
      )

  object ReportRow:
    def of(report: ReviewArticle.Report): ReportRow =
      ReportRow(
        reviewer = report.reviewer.wire,
        verdict = report.verdict.transformInto[VerdictWord],
        findings = report.findings.map(LedgerStored.finding),
        explainBack = report.explainBack,
        emptySlots = Some(report.emptySlots),
        proposals = Some(report.proposals.map(_.transformInto[ProposalRow])),
        checks = Some(report.checks.map(CheckRow.of)),
        spotChecks = Some(report.spotChecks.map(_.transformInto[SpotRow])),
        notMaterial = Some(report.notMaterial.map(AsideRow.of))
      )

  final case class MergedRow(
      round: Ledger.Round,
      verdict: VerdictWord,
      findings: Vector[LedgerStored.Finding],
      explainBack: Option[ReviewArticle.ExplainBack],
      emptySlots: Option[Vector[ReviewArticle.Slot]],
      proposals: Option[Vector[ProposalRow]],
      deferred: Option[Vector[Ledger.Finding.Id]]
  ) derives KindlingsJsonValueCodec:
    def merged: Option[ReviewArticle.Merged] =
      all(findings).map(found =>
        ReviewArticle.Merged(
          round = round,
          verdict = verdict.transformInto[ReviewArticle.Verdict],
          findings = found,
          explainBack = explainBack,
          emptySlots = emptySlots.getOrElse(Vector.empty),
          proposals = proposals.getOrElse(Vector.empty).map(_.transformInto[ApprovalService.SourceProposal]),
          deferred = deferred.getOrElse(Vector.empty)
        )
      )

  object MergedRow:
    def of(merged: ReviewArticle.Merged): MergedRow =
      MergedRow(
        round = merged.round,
        verdict = merged.verdict.transformInto[VerdictWord],
        findings = merged.findings.map(LedgerStored.finding),
        explainBack = merged.explainBack,
        emptySlots = Some(merged.emptySlots),
        proposals = Some(merged.proposals.map(_.transformInto[ProposalRow])),
        deferred = Some(merged.deferred)
      )

  final case class RecheckRow(
      reviewer: Ledger.Reviewer.Wire,
      checks: Option[Vector[CheckRow]],
      findings: Vector[LedgerStored.Finding],
      lessons: Option[Vector[Ledger.Lesson.Text]]
  ) derives KindlingsJsonValueCodec:
    def recheck: Option[Ledger.Recheck] =
      for
        named <- Ledger.Reviewer.read(reviewer)
        found <- all(findings)
      yield Ledger.Recheck(
        reviewer = named,
        checks = checks.getOrElse(Vector.empty).map(_.check),
        findings = found,
        lessons = lessons.getOrElse(Vector.empty)
      )

  object RecheckRow:
    def of(recheck: Ledger.Recheck): RecheckRow =
      RecheckRow(
        reviewer = recheck.reviewer.wire,
        checks = Some(recheck.checks.map(CheckRow.of)),
        findings = recheck.findings.map(LedgerStored.finding),
        lessons = Some(recheck.lessons)
      )

  final case class EditRow(
      index: Draft.Index,
      op: OpWord,
      anchor: Draft.Anchor,
      text: Option[Draft.Passage],
      problem: Option[Json]
  ) derives KindlingsJsonValueCodec:
    def edit: ReviewArticle.Fix.Edit =
      ReviewArticle.Fix.Edit(
        index = index,
        op = op.transformInto[Draft.Op],
        anchor = anchor,
        text = text.getOrElse(Draft.Passage.none),
        skipped = problem.flatMap(Skip.of)
      )

  object EditRow:
    def of(edit: ReviewArticle.Fix.Edit): EditRow =
      EditRow(
        index = edit.index,
        op = edit.op.transformInto[OpWord],
        anchor = edit.anchor,
        text = Some(edit.text),
        problem = edit.skipped.map(Skip.json)
      )

  final case class RejectionRow(
      id: Ledger.Finding.Id,
      reason: Ledger.Reason,
      citekey: Citekey,
      quote: Ledger.Closure.Quote,
      ratio: Ledger.Evidence.Ratio
  ) derives KindlingsJsonValueCodec

  final case class DeclinedRow(id: Ledger.Finding.Id, reason: Ledger.Reason) derives KindlingsJsonValueCodec

  final case class PairRow(src: Citekey, dst: Citekey) derives KindlingsJsonValueCodec

  final case class SetAsideRow(id: Ledger.Finding.Id, pair: PairRow, reason: Ledger.Reason)
      derives KindlingsJsonValueCodec

  final case class FixRow(
      body: Article.Body,
      edits: Option[Vector[EditRow]],
      applied: Option[Vector[Ledger.Finding.Id]],
      rejected: Option[Vector[RejectionRow]],
      unverified: Option[Vector[Ledger.Finding.Id]],
      unresolvedMoved: Option[Vector[ReviewArticle.Fix.Moved]],
      notes: ReviewArticle.Fix.Notes,
      wordsBefore: Draft.Words,
      wordsAfter: Draft.Words,
      reasons: Option[Vector[ReasonRow]],
      wontFix: Option[Vector[DeclinedRow]],
      setAside: Option[Vector[SetAsideRow]],
      repaired: Option[Vector[Ledger.Finding.Id]],
      repairs: Option[Vector[ReviewArticle.Fix.Repair]],
      notFixed: Option[Vector[DeclinedRow]],
      pairsAside: Option[Vector[AsideRow]]
  ) derives KindlingsJsonValueCodec:
    def fix: Option[ReviewArticle.Fix] =
      Some(
        ReviewArticle.Fix(
          body = body,
          edits = edits.getOrElse(Vector.empty).map(_.edit),
          applied = applied.getOrElse(Vector.empty),
          rejected = rejected.getOrElse(Vector.empty).map(_.transformInto[Ledger.Rejection]),
          unverified = unverified.getOrElse(Vector.empty),
          unresolvedMoved = unresolvedMoved.getOrElse(Vector.empty),
          notes = notes,
          wordsBefore = wordsBefore,
          wordsAfter = wordsAfter,
          reasons =
            reasons.getOrElse(Vector.empty).map(reason => ReviewArticle.Fix.Reason(reason.citekey, reason.reason)),
          wontFix = wontFix.getOrElse(Vector.empty).map(_.transformInto[Ledger.Declined]),
          setAside = setAside
            .getOrElse(Vector.empty)
            .map(aside =>
              Ledger.SetAside(aside.id, Ledger.Pair(src = aside.pair.src, dst = aside.pair.dst), aside.reason)
            ),
          repaired = repaired.getOrElse(Vector.empty),
          repairs = repairs.getOrElse(Vector.empty),
          notFixed = notFixed.getOrElse(Vector.empty).map(_.transformInto[Ledger.Declined]),
          pairsAside = pairsAside.getOrElse(Vector.empty).map(_.aside)
        )
      )

  object FixRow:
    def of(fix: ReviewArticle.Fix): FixRow =
      FixRow(
        body = fix.body,
        edits = Some(fix.edits.map(EditRow.of)),
        applied = Some(fix.applied),
        rejected = Some(fix.rejected.map(_.transformInto[RejectionRow])),
        unverified = Some(fix.unverified),
        unresolvedMoved = Some(fix.unresolvedMoved),
        notes = fix.notes,
        wordsBefore = fix.wordsBefore,
        wordsAfter = fix.wordsAfter,
        reasons = Some(fix.reasons.map(reason => ReasonRow(reason.citekey, reason.text))),
        wontFix = Some(fix.wontFix.map(_.transformInto[DeclinedRow])),
        setAside = Some(
          fix.setAside.map(aside =>
            SetAsideRow(aside.id, PairRow(src = aside.pair.src, dst = aside.pair.dst), aside.reason)
          )
        ),
        repaired = Some(fix.repaired),
        repairs = Some(fix.repairs),
        notFixed = Some(fix.notFixed.map(_.transformInto[DeclinedRow])),
        pairsAside = Some(fix.pairsAside.map(AsideRow.of))
      )

  final case class PatchedRow(written: Boolean, previousVersion: Option[Article.Version.Id], conflict: Boolean)
      derives KindlingsJsonValueCodec:
    def patched: ReviewArticle.Patched =
      ReviewArticle.Patched(
        written = if written then ReviewArticle.Patched.Written.Written else ReviewArticle.Patched.Written.Unwritten,
        previous = previousVersion,
        conflict = if conflict then ReviewArticle.Patched.Conflict.Conflict else ReviewArticle.Patched.Conflict.Clean
      )

  object PatchedRow:
    def of(patched: ReviewArticle.Patched): PatchedRow =
      PatchedRow(
        written = patched.written == ReviewArticle.Patched.Written.Written,
        previousVersion = patched.previous,
        conflict = patched.conflict == ReviewArticle.Patched.Conflict.Conflict
      )

  private def all(findings: Vector[LedgerStored.Finding]): Option[Vector[Ledger.Finding]] =
    val read = findings.map(_.finding)
    Option.when(read.forall(_.isDefined))(read.flatten)

  private def codec[S, A](decoded: S -> Option[A], encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          readFromString[Option[S]](Text.raw(output))(using summon[KindlingsJsonValueCodec[Option[S]]])
            .flatMap(decoded)
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Skip:
    def of(problem: Json): Option[ReviewArticle.Fix.Skipped] = problem match
      case Json.Null      => None
      case Json.Str(text) => Some(Text.skipped(text))
      case other          => Some(Text.skipped(writeToString(other)(using JsonCodec.jsonValueCodec)))
    def json(skipped: ReviewArticle.Fix.Skipped): Json = Json.Str(Text.skippedText(skipped))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
    def skipped(text: String): ReviewArticle.Fix.Skipped = ReviewArticle.Fix.Skipped.lift.carried(carry(text))
    def skippedText(skipped: ReviewArticle.Fix.Skipped): String = unwrap(lift.carried(skipped))
