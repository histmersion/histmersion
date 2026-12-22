package com.histmersion
package domain.research.stored

import domain.automation.agents.{Checkpoint, RunApprovals, RunSteps}
import domain.automation.subjects.AgentRun
import domain.kernel.time.Year
import domain.library.Citekey
import domain.library.citations.{Cited, Edge}
import domain.library.findings.Finding
import domain.library.sources.Source
import domain.research.articles.review.Ledger
import domain.research.articles.{Article, Slug}
import domain.research.workflows.{CompileArticle, CompileDraft, CompileEvidence}
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import util.jobs.RunJobs

import com.github.plokhotnyuk.jsoniter_scala.core.{readFromString, writeToString, JsonReaderException, JsonValueCodec}
import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterderivation.annotations.named
import io.github.iltotore.iron.constraint.any.Pure
import io.scalaland.chimney.dsl.*

private[research] object CompileCheckpoints:
  def codecs(decided: RunSteps.Codec[RunApprovals.Decided]): CompileArticle.Codecs = Codecs(decided)

  final private class Codecs(approval: RunSteps.Codec[RunApprovals.Decided]) extends CompileArticle.Codecs:
    def snapshot: RunSteps.Codec[CompileArticle.Snapshot] =
      codec[SnapshotRow, CompileArticle.Snapshot](row => Some(row.snapshot), SnapshotRow.of)
    def found: RunSteps.Codec[CompileArticle.Found] =
      codec[FoundRow, CompileArticle.Found](row => Some(row.found), FoundRow.of)
    def extracted: RunSteps.Codec[CompileEvidence.Extracted] =
      codec[ExtractedRow, CompileEvidence.Extracted](row => Some(row.extracted), ExtractedRow.of)
    def evidence: RunSteps.Codec[CompileEvidence.Evidence] =
      codec[EvidenceRow, CompileEvidence.Evidence](row => Some(row.evidence), EvidenceRow.of)
    def drafted: RunSteps.Codec[CompileDraft.Drafted] =
      codec[DraftRow, CompileDraft.Drafted](row => Some(row.drafted), DraftRow.of)
    def decided: RunSteps.Codec[RunApprovals.Decided] = approval
    def written: RunSteps.Codec[CompileArticle.Written] =
      codec[WrittenRow, CompileArticle.Written](row => Some(row.outcome), WrittenRow.of)
    def review: RunSteps.Codec[Option[AgentRun.Id]] =
      codec[Option[AgentRun.Id], Option[AgentRun.Id]](Some(_), identity)(using
        summon[KindlingsJsonValueCodec[Option[AgentRun.Id]]]
      )
    def closed: RunSteps.Codec[RunJobs.Progress] = codec[RunJobs.Progress, RunJobs.Progress](Some(_), identity)

  enum ModeWord derives KindlingsJsonValueCodec:
    @named("create") case Create
    @named("extend") case Extend

  enum ConfidenceWord derives KindlingsJsonValueCodec:
    @named("high") case High
    @named("medium") case Medium
    @named("low") case Low
    @named("contested") case Contested

  final case class ReasonRow(citekey: Citekey, reason: Article.Rationale) derives KindlingsJsonValueCodec

  final case class SnapshotRow(
      slug: Slug,
      mode: ModeWord,
      title: Article.Title,
      kind: Article.Kind.Word,
      body: Article.Body,
      updatedAt: Option[Article.Time],
      query: Option[Article.Filter.Query],
      topics: Option[Vector[Article.Filter.Topic]],
      tags: Option[Vector[Article.Tag]],
      filter: Option[CoverageStored],
      reasons: Option[Vector[ReasonRow]]
  ) derives KindlingsJsonValueCodec:
    def snapshot: CompileArticle.Snapshot =
      val stated = query.nonEmpty || topics.exists(_.nonEmpty) || tags.exists(_.nonEmpty)
      CompileArticle.Snapshot(
        slug = slug,
        mode = mode.transformInto[CompileDraft.Mode],
        title = title,
        kind = kind,
        body = body,
        updatedAt = updatedAt,
        filter = filter
          .map(_.filter)
          .orElse(
            Option.when(stated)(
              Article.Filter(
                query = query,
                topics = topics.getOrElse(Vector.empty),
                tags = tags.getOrElse(Vector.empty),
                status = Vector.empty,
                places = Vector.empty,
                authors = Vector.empty,
                from = None,
                to = None,
                extraQueries = Vector.empty
              )
            )
          ),
        tags = tags.getOrElse(Vector.empty),
        reasons = reasons.getOrElse(Vector.empty).map(_.transformInto[CompileDraft.Reason])
      )

  object SnapshotRow:
    def of(snapshot: CompileArticle.Snapshot): SnapshotRow =
      SnapshotRow(
        slug = snapshot.slug,
        mode = snapshot.mode.transformInto[ModeWord],
        title = snapshot.title,
        kind = snapshot.kind,
        body = snapshot.body,
        updatedAt = snapshot.updatedAt,
        query = snapshot.filter.flatMap(_.query),
        topics = Some(snapshot.filter.fold(Vector.empty[Article.Filter.Topic])(_.topics)),
        tags = Some(snapshot.tags),
        filter = snapshot.filter.map(filter =>
          CoverageStored(
            filter.query,
            filter.topics,
            filter.tags,
            filter.status,
            filter.places,
            filter.authors,
            from = filter.from,
            to = filter.to,
            extraQueries = filter.extraQueries
          )
        ),
        reasons = Some(snapshot.reasons.map(_.transformInto[ReasonRow]))
      )

  final case class FactRow(
      citekey: Citekey,
      title: Source.Title,
      year: Option[Year],
      status: ReviewCheckpoints.StatusWord
  ) derives KindlingsJsonValueCodec:
    def fact: CompileEvidence.Fact =
      CompileEvidence.Fact(citekey, title, year, status.transformInto[Source.Status])

  object FactRow:
    def of(fact: CompileEvidence.Fact): FactRow =
      FactRow(fact.citekey, fact.title, fact.year, fact.status.transformInto[ReviewCheckpoints.StatusWord])

  final case class FoundRow(
      filter: CompileEvidence.Line,
      total: CompileEvidence.Count,
      sources: Vector[FactRow],
      toExtract: Vector[Citekey]
  ) derives KindlingsJsonValueCodec:
    def found: CompileArticle.Found = CompileArticle.Found(filter, total, sources.map(_.fact), toExtract)

  object FoundRow:
    def of(found: CompileArticle.Found): FoundRow =
      FoundRow(found.filter, found.total, found.sources.map(FactRow.of), found.toExtract)

  final case class ClaimRow(
      citekey: Citekey,
      claim: CompileEvidence.Text,
      quote: CompileEvidence.Text,
      date: Option[CompileEvidence.Text],
      place: Option[CompileEvidence.Text],
      confidence: ConfidenceWord,
      ratio: Ledger.Evidence.Ratio
  ) derives KindlingsJsonValueCodec

  final case class ExtractedRow(
      citekey: Citekey,
      claims: Vector[ClaimRow],
      notUsed: Option[Article.Rationale],
      dropped: Option[Vector[CompileEvidence.Text]]
  ) derives KindlingsJsonValueCodec:
    def extracted: CompileEvidence.Extracted =
      CompileEvidence.Extracted(
        citekey = citekey,
        claims = claims.map(claim =>
          CompileEvidence.Claim(
            citekey = claim.citekey,
            claim = claim.claim,
            quote = claim.quote,
            date = claim.date,
            place = claim.place,
            confidence = claim.confidence.transformInto[Finding.Confidence],
            ratio = claim.ratio
          )
        ),
        notUsed = notUsed,
        dropped = dropped.getOrElse(Vector.empty)
      )

  object ExtractedRow:
    def of(extracted: CompileEvidence.Extracted): ExtractedRow =
      ExtractedRow(
        citekey = extracted.citekey,
        claims = extracted.claims.map(claim =>
          ClaimRow(
            citekey = claim.citekey,
            claim = claim.claim,
            quote = claim.quote,
            date = claim.date,
            place = claim.place,
            confidence = claim.confidence.transformInto[ConfidenceWord],
            ratio = claim.ratio
          )
        ),
        notUsed = extracted.notUsed,
        dropped = Option.when(extracted.dropped.nonEmpty)(extracted.dropped)
      )

  final case class OmittedRow(citekey: Citekey, reason: Article.Rationale) derives KindlingsJsonValueCodec

  final case class EvidenceRow(
      filter: CompileEvidence.Line,
      total: CompileEvidence.Count,
      sources: Vector[FactRow],
      claims: Map[Citekey, CompileEvidence.Count],
      edges: Vector[ReviewCheckpoints.EdgeRow],
      disputed: Vector[Citekey],
      notUsed: Vector[OmittedRow]
  ) derives KindlingsJsonValueCodec:
    def evidence: CompileEvidence.Evidence =
      val facts = sources.map(_.fact)
      CompileEvidence.Evidence(
        filter = filter,
        total = total,
        sources = facts,
        weights = facts.flatMap(fact => claims.get(fact.citekey).map(CompileEvidence.Weight(fact.citekey, _))),
        edges = edges.map(edge =>
          Cited.Graph.Link(from = edge.from, to = edge.to, kind = edge.kind.transformInto[Edge.Kind])
        ),
        disputed = disputed,
        notUsed = notUsed.map(row => CompileEvidence.Omitted(row.citekey, row.reason))
      )

  object EvidenceRow:
    def of(evidence: CompileEvidence.Evidence): EvidenceRow =
      EvidenceRow(
        filter = evidence.filter,
        total = evidence.total,
        sources = evidence.sources.map(FactRow.of),
        claims = evidence.weights.map(weight => weight.citekey -> weight.claims).toMap,
        edges = evidence.edges.map(edge =>
          ReviewCheckpoints.EdgeRow(
            from = edge.from,
            kind = edge.kind.transformInto[ReviewCheckpoints.EdgeWord],
            to = edge.to
          )
        ),
        disputed = evidence.disputed,
        notUsed = evidence.notUsed.map(omitted => OmittedRow(omitted.citekey, omitted.reason))
      )

  final case class DraftRow(
      slug: Slug,
      mode: ModeWord,
      title: Article.Title,
      kind: Article.Kind.Word,
      text: Article.Body,
      summary: Option[Article.Summary],
      section: Option[Article.Patch.Section],
      cited: Option[Vector[Citekey]],
      notUsed: Option[Vector[CompileDraft.Text]],
      problems: Option[Vector[CompileDraft.Text]],
      filter: Option[CompileEvidence.Line],
      reasons: Option[Vector[ReasonRow]]
  ) derives KindlingsJsonValueCodec:
    def drafted: CompileDraft.Drafted =
      CompileDraft.Drafted(
        slug = slug,
        mode = mode.transformInto[CompileDraft.Mode],
        title = title,
        kind = kind,
        text = text,
        summary = summary,
        section = section,
        cited = cited.getOrElse(Vector.empty),
        notUsed = notUsed.getOrElse(Vector.empty),
        problems = problems.getOrElse(Vector.empty),
        filter = filter.getOrElse(Text.line),
        reasons = reasons.getOrElse(Vector.empty).map(_.transformInto[CompileDraft.Reason])
      )

  object DraftRow:
    def of(drafted: CompileDraft.Drafted): DraftRow =
      DraftRow(
        slug = drafted.slug,
        mode = drafted.mode.transformInto[ModeWord],
        title = drafted.title,
        kind = drafted.kind,
        text = drafted.text,
        summary = drafted.summary,
        section = drafted.section,
        cited = Some(drafted.cited),
        notUsed = Some(drafted.notUsed),
        problems = Some(drafted.problems),
        filter = Some(drafted.filter),
        reasons = Some(drafted.reasons.map(_.transformInto[ReasonRow]))
      )

  type Wrote = Wrote.T
  object Wrote extends Newtype[Boolean, Pure]:
    def of(wrote: CompileArticle.Wrote): Wrote = carry(wrote == CompileArticle.Wrote.Written)
    def read(wrote: Wrote): CompileArticle.Wrote =
      if unwrap(wrote) then CompileArticle.Wrote.Written else CompileArticle.Wrote.Unwritten

  final case class WrittenRow(
      written: Wrote,
      why: CompileArticle.Why,
      previousVersion: Option[Article.Version.Id]
  ) derives KindlingsJsonValueCodec:
    def outcome: CompileArticle.Written = CompileArticle.Written(Wrote.read(written), why, previousVersion)

  object WrittenRow:
    def of(written: CompileArticle.Written): WrittenRow =
      WrittenRow(Wrote.of(written.written), written.why, written.previousVersion)

  private def codec[S, A](decoded: S -> Option[A], encoded: A -> S)(using JsonValueCodec[S]): RunSteps.Codec[A] =
    new RunSteps.Codec[A]:
      def read(output: Checkpoint.Output): Either[RunSteps.Feedback, A] =
        try
          Option(readFromString[S](Text.raw(output)))
            .flatMap(decoded)
            .toRight(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
        catch case _: JsonReaderException => Left(RunSteps.Feedback("the checkpoint is not the step's stored shape"))
      def write(value: A): Checkpoint.Output = Text.output(writeToString(encoded(value)))

  private object Text extends Newtype[String, Pure]:
    def raw(output: Checkpoint.Output): String = unwrap(lift.carried(output))
    def output(document: String): Checkpoint.Output = Checkpoint.Output.lift.carried(carry(document))
    def line: CompileEvidence.Line = CompileEvidence.Line.lift.carried(carry(""))
