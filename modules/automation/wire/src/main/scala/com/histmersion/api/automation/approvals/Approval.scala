package com.histmersion
package api.automation.approvals

import api.kernel.Markdown
import api.kernel.creator.Creation
import api.kernel.problem.Problem
import kernel.Newtype
import kernel.boundary.json.NewtypeJson.given
import kernel.boundary.json.WireConfig.given
import kernel.boundary.text.Show.shown
import util.nonempty.NonEmptyVector

import hearth.kindlings.jsoniterderivation.KindlingsJsonValueCodec
import hearth.kindlings.jsoniterjson.Json
import hearth.kindlings.jsoniterjson.codec.JsonCodec.jsonValueCodec
import hearth.kindlings.tapirschemaderivation.KindlingsSchema
import io.github.iltotore.iron.constraint.any.Pure
import sttp.tapir.{Schema, Validator}
import Schema.annotations.{encodedName, validate, validateEach}

import java.time.Instant

@encodedName("ApprovalInfo")
final case class Approval(
    id: Approval.Id,
    runId: Option[Approval.Run],
    seq: Option[Approval.Count],
    kind: Approval.Word,
    subject: Option[Approval.Word],
    state: Approval.Word,
    citekey: Option[Approval.Word],
    status: Option[Approval.Word],
    current: Option[Approval.Word],
    edgeKind: Option[Approval.Word],
    target: Option[Approval.Word],
    evidence: Option[Approval.Word],
    quote: Option[Approval.Word],
    proposal: Json,
    note: Option[Approval.Word],
    result: Option[Approval.Word],
    createdAt: Approval.At,
    decidedAt: Option[Approval.At],
    creator: Creation,
    decidedBy: Option[Approval.Word],
    actor: Approval.Word,
    decideBy: Option[Approval.At]
) derives KindlingsJsonValueCodec,
      KindlingsSchema

object Approval:
  type Id = Id.T
  object Id extends Newtype[Long, Pure]
  type Word = Word.T
  object Word extends Newtype[String, Pure]:
    def open: Word = Word("open")
    def states: Validator[Word] = Validator.enumeration(
      List(open, Word("all"), Word("approved"), Word("rejected"), Word("failed")),
      value => Some(unwrap(value))
    )
    def decisions: Validator[Word] = Validator.enumeration(
      List(Word("approve"), Word("reject")),
      value => Some(unwrap(value))
    )
  type Run = Run.T
  object Run extends Newtype[String, Pure]
  type At = At.T
  object At extends Newtype[Instant, Pure]
  type Count = Count.T
  object Count extends Newtype[Int, Pure]:
    def positive: Validator[Count] = Validator.min(1).contramap(unwrap)
    private[approvals] def any(count: Count): Boolean = unwrap(count) > 0
  type Flag = Flag.T
  object Flag extends Newtype[Boolean, Pure]

  @encodedName("ApprovalQuery")
  final case class Query(
      @validateEach(Word.states)
      state: Option[Word],
      kind: Option[Word],
      subject: Option[Word],
      goal: Option[Word],
      decidedBy: Option[Word],
      @validateEach(Count.positive) limit: Option[Count],
      before: Option[Id],
      upTo: Option[Id]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ApprovalFacet")
  final case class Facet(value: Word, count: Count) derives KindlingsJsonValueCodec, KindlingsSchema

  @encodedName("ApprovalsPage")
  final case class Page(
      approvals: Vector[Approval],
      next: Option[Id],
      states: Vector[Facet],
      kinds: Vector[Facet],
      decidedBy: Vector[Facet]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ApprovalDigestKind")
  final case class Group(
      kind: Word,
      decidedBy: Word,
      count: Count,
      oldest: At,
      ids: Vector[Id],
      subjects: Vector[Facet]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ApprovalDigest")
  final case class Digest(
      at: At,
      total: Count,
      kinds: Vector[Group],
      heldForPerson: Count,
      lastWritten: Option[At],
      goalPlansWait: Option[Word]
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ApprovalBulkResult")
  final case class BulkResult(
      decision: Word,
      dryRun: Flag,
      matched: Count,
      decided: Vector[Id],
      failed: Vector[Failure],
      left: Count
  ) derives KindlingsJsonValueCodec,
        KindlingsSchema

  @encodedName("ApprovalBulkFailed")
  final case class Failure(id: Id, problems: NonEmptyVector[Problem]) derives KindlingsJsonValueCodec, KindlingsSchema

  object Asked:
    import kernel.boundary.json.WireConfig.Strict.given

    @encodedName("ApprovalDecision")
    final case class Decision(note: Option[Word]) derives KindlingsJsonValueCodec, KindlingsSchema

    @encodedName("ApprovalBulkDecide")
    final case class Bulk(
        @validate(Word.decisions)
        decision: Word,
        kind: Option[Word],
        subject: Option[Word],
        ids: Option[Vector[Id]],
        note: Option[Word],
        dryRun: Option[Flag],
        @validateEach(Count.positive) limit: Option[Count]
    ) derives KindlingsJsonValueCodec,
          KindlingsSchema

  export Asked.{Bulk, Decision}

  private def about(row: Approval): String =
    val subject = row.subject.orElse(row.citekey).fold("")(_.shown)
    if row.kind == Word("status-change") then s"$subject → ${row.status.fold("?")(_.shown)}"
    else if row.kind == Word("edge") then
      s"$subject ${row.edgeKind.fold("?")(_.shown)} ${row.target.fold("?")(_.shown)}"
    else subject

  def markdown(row: Approval): Markdown = Markdown.lines(
    Vector(
      s"# Approval ${row.id.shown}: ${row.kind.shown}",
      "",
      s"${row.state.shown}: ${about(row)}",
      s"Decision: ${row.actor.shown}${row.decideBy.fold("")(at => s"; decide by ${at.shown}")}",
      row.evidence.fold("")(_.shown),
      row.result.fold("")(_.shown)
    )
  )

  def markdown(page: Page): Markdown =
    Markdown.lines(if page.approvals.isEmpty then Vector("_No approvals._")
    else
      page.approvals.map(row =>
        s"- #${row.id.shown} **${row.state.shown}** ${row.kind.shown}: ${about(row)} (${row.actor.shown}${row.decideBy
            .fold("")(at => s"; decide by ${at.shown}")})"
      ))

  def markdown(digest: Digest): Markdown = Markdown.lines(
    Vector(s"### ${digest.total.shown} open approvals", "") ++ digest.kinds.map(group =>
      s"- ${group.kind.shown}: ${group.count.shown} (${group.decidedBy.shown})"
    ) ++ Option.when(Count.any(digest.heldForPerson))(
      s"- ${digest.heldForPerson.shown} manager item(s) held for a person"
    ) ++
      digest.lastWritten.map(at => s"- the daily digest was last written to the worklog at ${at.shown}") ++
      digest.goalPlansWait.map(wait => s"- **${wait.shown}**; a person may still approve one")
  )

  def line(digest: Digest): Markdown = line(digest, Count(0))

  def line(digest: Digest, heldForPerson: Count): Markdown =
    val held = Option.when(Count.any(heldForPerson))(s"${heldForPerson.shown} manager item(s) held for a person")
    val parts = digest.kinds.map(group =>
      s"${group.kind.shown} ${group.count.shown} (oldest ${group.oldest.shown}, decided by ${group.decidedBy.shown})"
    ) ++ held.toVector
    Markdown.lines(
      Vector(
        if parts.isEmpty then "approval digest: nothing waits for a person"
        else
          s"approval digest: ${digest.total.shown} approval(s) open — " + parts.mkString("; ") +
            "; decide a whole kind at once: histmersion agent decide-all (or the Approvals window)"
      )
    )

  def markdown(bulk: BulkResult): Markdown = Markdown.lines(
    Vector(
      s"${bulk.decision.shown}: ${bulk.decided.size.toString} of ${bulk.matched.shown}; ${bulk.failed.size.toString} refused; ${bulk.left.shown} open left"
    )
  )
